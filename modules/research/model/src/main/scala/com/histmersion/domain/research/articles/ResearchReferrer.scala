package com.histmersion
package domain.research.articles

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.{Deletion, Rename, Source}
import util.data.exchange.Carried
import util.database.SharedState

import java.time.Clock

import scala.annotation.tailrec

sealed trait ResearchReferrer extends Source.Referrer:
  def recorded(deletion: Deletion)(using WriteTx): Either[Problems, Option[Deletion.LogEntry]] =
    Source.Referrer.unrecorded

object ResearchReferrer:
  def apply(repository: Article.Repository, clock: Clock): ResearchReferrer =
    Implementation(repository = repository, clock = clock)

  final private class Implementation(repository: Article.Repository, clock: Clock) extends ResearchReferrer:
    def renamed(rename: Rename, shorts: Set[Citekey], creator: Creator)(using
        WriteTx
    ): Either[Problems, Source.Referrer.Renamed] =
      for
        moved <- repository.repointed(from = rename.from, to = rename.to)
        found <- repository.naming(Vector(rename.needle))
        links <- repository.links(found.map(_.slug).toSet)
        retexts = retexted(found, links.toSet, rename, shorts, clock)
        _ <- repository.retext(retexts.map(_._1), creator)
      yield referred(moved, retexts)

    def report(source: Source, keys: Vector[Citekey], shorts: Set[Citekey])(using
        ReadTx
    ): Either[Problems, Deletion.Report] =
      for
        linking <- repository.backlinks(Article.Target.lift.carried(source.citekey), Article.Link.Kind.Source)
        found <- repository.naming(needles(keys))
      yield reported(keys, shorts, linking, found)

    def deleting(source: Source, keys: Vector[Citekey])(using WriteTx): Either[Problems, Unit] =
      repository.naming(needles(keys)).flatMap(found => repository.reasoned(uncovered(found, keys.toSet, clock)))

  final class InMemory(state: SharedState[ResearchState], clock: Clock, site: Option[Carried.Site] = None)
      extends ResearchReferrer,
        Source.Referrer.Held:
    def saved: Source.Referrer.Saved = Restore(state, state.get())

    def renamed(rename: Rename, shorts: Set[Citekey], creator: Creator)(using
        WriteTx
    ): Either[Problems, Source.Referrer.Renamed] =
      state.joined {
        @tailrec
        def attempt(): Either[Problems, Source.Referrer.Renamed] =
          val kept = state.get()
          val (repointed, moved) = kept.repointed(from = rename.from, to = rename.to)
          val retexts = retexted(listed(repointed), repointed.links, rename, shorts, clock)
          repointed.retextedAll(retexts.map(_._1).toList, creator) match
            case Left(problems) => Left(problems)
            case Right(written) =>
              if state.compareAndSet(before = kept, after = site.fold(written)(written.recorded(kept, _))) then
                Right(referred(moved, retexts))
              else attempt()
        attempt()
      }

    def report(source: Source, keys: Vector[Citekey], shorts: Set[Citekey])(using
        ReadTx
    ): Either[Problems, Deletion.Report] = {
      val kept = state.get()
      val cited = Article.Target.lift.carried(source.citekey)
      val linking = kept.links.toVector
        .filter(link => link.kind == Article.Link.Kind.Source && link.target == cited)
        .flatMap(link => kept.articles.get(link.from))
        .map(article => Article.Backlink(article.slug, article.title))
      Right(reported(keys, shorts, linking, listed(kept)))
    }

    def deleting(source: Source, keys: Vector[Citekey])(using WriteTx): Either[Problems, Unit] =
      state.joined {
        @tailrec
        def attempt(): Either[Problems, Unit] =
          val kept = state.get()
          kept.reasoned(uncovered(listed(kept), keys.toSet, clock).toList) match
            case Left(problems) => Left(problems)
            case Right(written) =>
              if state.compareAndSet(before = kept, after = written.unsourced(source.citekey)) then Right(())
              else attempt()
        attempt()
      }

  final private class Restore(state: SharedState[ResearchState], kept: ResearchState) extends Source.Referrer.Saved:
    def restore(): Unit = state.set(kept)

  private def listed(state: ResearchState): Vector[Article] = state.articles.values.toVector.sortBy(_.slug)

  def needles(keys: Vector[Citekey]): Vector[Rename.Needle] = keys.map(Rename.Needle.of).distinct

  def retexted(
      found: Vector[Article],
      links: Set[Article.Link],
      rename: Rename,
      shorts: Set[Citekey],
      clock: Clock
  ): Vector[(Article.Rename.Retext, Rename.Count)] =
    val to = rename.target(shorts)
    found.flatMap { article =>
      val body = Rename.Text.lift.carried(article.body).retargeted(to)
      val summary = article.summary.map(text => Rename.Text.lift.carried(text).retargeted(to))
      val rekeyed = article.reasons.keys.count(target => target.citekey.flatMap(to).nonEmpty)
      val moved = body.links + summary.fold(Rename.Count.zero)(_.links) +
        Rename.Count.lift.carried(Article.Rows.of(rekeyed))
      Option.when(moved != Rename.Count.zero)(
        Article.Rename.Retext(
          slug = article.slug,
          text = Article.Rename.Text(
            body = Article.Body.lift.carried(body.text),
            summary = summary.map(retargeted => Article.Summary.lift.carried(retargeted.text)),
            reasons = article.reasons.map((target, text) =>
              target.citekey.flatMap(to).fold(target)(Article.Target.lift.carried(_)) -> text
            )
          ),
          links = links.filter(_.from == article.slug).map(relinked(rename, shorts)),
          expected = article.updated,
          at = Article.Time.following(article.updated, clock)
        ) -> moved
      )
    }

  private def relinked(rename: Rename, shorts: Set[Citekey])(link: Article.Link): Article.Link =
    val moving =
      link.target.citekey.exists(name => name == rename.from || name == rename.to || shorts.contains(name))
    if moving then
      Article.Link(from = link.from, kind = Article.Link.Kind.Source, target = Article.Target.lift.carried(rename.to))
    else link

  def referred(moved: Article.Rows, retexts: Vector[(Article.Rename.Retext, Rename.Count)]): Source.Referrer.Renamed =
    val rows = Rename.Count.lift.carried(moved)
    Source.Referrer.Renamed(
      columns = Vector(Source.Referrer.Column(table = Source.Referrer.Table("article_links.target"), rows = rows))
        .filter(_.rows != Rename.Count.zero),
      texts = retexts.map((retext, links) =>
        Source.Referrer.Text(owner = Source.Referrer.Owner.lift.carried(retext.slug), links = links)
      )
    )

  def reported(
      keys: Vector[Citekey],
      shorts: Set[Citekey],
      linking: Vector[Article.Backlink],
      found: Vector[Article]
  ): Deletion.Report =
    val names = keys.toSet ++ shorts
    val cited = found
      .filter(article =>
        (article.body +: article.summary.map(Article.Body.lift.carried(_)).toVector)
          .flatMap(_.targets)
          .flatMap(_.citekey)
          .exists(names.contains)
      )
      .map(article => Article.Backlink(article.slug, article.title))
    val blockers = (linking ++ cited).distinctBy(_.slug).sortBy(_.slug)
    val covering = found.filter(covers(keys.toSet)).map(_.slug)
    Deletion.Report(
      blockers = blockers.map(blocker =>
        Deletion.Blocker(
          kind = Deletion.Kind.Article,
          id = Deletion.Id.lift.carried(blocker.slug),
          title = Some(Deletion.Title.lift.carried(blocker.title))
        )
      ),
      counts = Deletion.Count.present(
        Vector(
          Deletion.Count(
            Deletion.Part.CoverageReasons,
            Deletion.Rows.lift.carried(Article.Rows.of(covering.size))
          )
        )
      ),
      coverage = covering.map(Deletion.Coverage.lift.carried(_)),
      mentions = Vector.empty
    )

  def uncovered(found: Vector[Article], keys: Set[Citekey], clock: Clock): Vector[Article.Reasoned] =
    found
      .filter(covers(keys))
      .map(article =>
        Article.Reasoned(
          slug = article.slug,
          reasons = article.reasons.filterNot((target, _) => target.citekey.exists(keys.contains)),
          expected = article.updated,
          at = Article.Time.following(article.updated, clock)
        )
      )

  private def covers(keys: Set[Citekey])(article: Article): Boolean =
    article.reasons.keys.exists(_.citekey.exists(keys.contains))
