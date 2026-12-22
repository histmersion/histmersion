package com.histmersion
package domain.library.acquisition

import domain.automation.subjects.{Goal, Subject, SubjectService}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.library.Citekey
import domain.library.sources.{Source, SourceService}
import kernel.Newtype
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, LocalDate}

import scala.caps.SharedCapability

final class Sweeping(
    candidates: CandidateService,
    sources: SourceService,
    subjects: SubjectService,
    articles: Sweeping.Articles,
    worklist: WorklistService,
    searching: Searching,
    settings: Live[Sweeping.Settings],
    clock: Clock
) extends SharedCapability:
  import Sweeping.*

  def sweep(goal: Worklist.Goal, mode: Recheck.Mode, creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, Report] =
    prepared(goal, mode, creator).flatMap(publish)

  def prepared(goal: Worklist.Goal, mode: Recheck.Mode, creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, Prepared] =
    val config = settings.current
    val today = LocalDate.now(clock)
    for
      target <- subjects
        .goal(Goal.Slug.lift.carried(goal))
        .flatMap(_.toRight(NonEmptyVector.one(Problem.Missing(goal))))
      links <- subjects.links(target.slug)
      cited <- links
        .filter(_.kind == Goal.Link.Kind.Article)
        .foldLeft[Either[Problems, Vector[Citekey]]](Right(Vector.empty))((before, link) =>
          for kept <- before; next <- articles.cited(link.ref) yield kept ++ next
        )
      chosen = config.sources.first(
        (links
          .filter(_.kind == Goal.Link.Kind.Source)
          .flatMap(link => Citekey.lift.parsed(link.ref).toOption) ++ cited).distinct
      )
      dois <- chosen.foldLeft[Either[Problems, Vector[Work.Doi]]](Right(Vector.empty)) { (before, citekey) =>
        for
          found <- before
          source <- sources.get(citekey)
        yield found ++ source.doi.flatMap(doi => Work.Doi.parsed(Work.Written.lift.carried(doi)))
      }
      saved <- candidates.watches(goal)
      queries = links.filter(_.kind == Goal.Link.Kind.Query).map(_.ref).distinct match
        case empty if empty.isEmpty => Vector(Subject.lift.carried(target.title))
        case asked                  => asked
      queryKeys = queries.flatMap(query =>
        config.indexes.map(index =>
          Candidate.WatchKey(goal, Candidate.WatchKind.Query, Candidate.Subject.lift.carried(query), index)
        )
      )
      citingKeys = dois.distinct.map(doi =>
        Candidate.WatchKey(
          goal,
          Candidate.WatchKind.Citing,
          Candidate.Subject.lift.carried(doi),
          Candidate.Index("openalex")
        )
      )
      authorKeys = dois.distinct.flatMap(doi =>
        searching.authors(doi).toOption.toVector.flatten match
          case authors =>
            config.authors
              .first((authors.headOption ++ authors.lastOption).toVector.distinct)
              .map(author => Candidate.WatchKey(goal, Candidate.WatchKind.Author, author, Candidate.Index("openalex")))
      )
      keys = (queryKeys ++ citingKeys ++ authorKeys).distinct
      watches = keys.map(key =>
        Candidate.Watch(key, saved.find(_.key == key).flatMap(_.watermark), None, None, Candidate.Count(0), creator)
      )
      read = watches.map { watch =>
        watch -> searching.read(watch.key, watch.watermark.getOrElse(config.lookback.since(today)), config.perWatch)
      }
      found = read.flatMap((watch, answer) =>
        answer.toOption.toVector.flatten.map(work => Found(work, Candidate.FoundBy.watch(watch.key)))
      )
      queued <- worklist.list(Worklist.Scope.All)
      held <- sources.holdingDois(found.flatMap(_.work.candidateDoi).map(Source.Doi.lift.carried(_)).toSet)
      known = held.keySet.map(Work.Doi.lift.carried(_)) ++ queued.flatMap(item =>
        Work.Doi.within(Work.Written.lift.carried(item.text))
      )
      deduped = Found.fresh(found, known)
      earlier <- candidates.dois(goal)
      changed = read.map { (watch, answer) =>
        watch
          .modify(_.watermark)
          .setTo(if mode == Recheck.Mode.DryRun then watch.watermark
          else answer.toOption.map(_ => today).orElse(watch.watermark))
          .modify(_.lastError)
          .setTo(answer.left.toOption.map(_.map(AcquisitionIssue.of)))
          .modify(_.lastFound)
          .setTo(Candidate.Count.ofSize(answer.getOrElse(Vector.empty)))
      }
      current <- candidates.list(
        CandidateService.Asked(Some(goal), Candidate.State.New, Paging.Size(1), Candidate.Offset.start)
      )
    yield Prepared(
      Report(
        goal,
        changed,
        found = Candidate.Count.ofSize(found),
        added = Candidate.Count.ofSize(
          deduped.works.filterNot(row => earlier.contains(Candidate.Doi.lift.carried(row.doi)))
        ),
        again = Candidate.Count.ofSize(
          deduped.works.filter(row => earlier.contains(Candidate.Doi.lift.carried(row.doi)))
        ),
        deduped.skipped,
        unseen = current.counts.find(_.state == Candidate.State.New).fold(Candidate.Count(0))(_.count),
        mode
      ),
      deduped.works.map(Found.candidate(_, goal, creator, Worklist.Time.of(clock), config))
    )

  def publish(prepared: Prepared)(using Granted.LibraryWrite): Either[Problems, Report] =
    publication.publish(prepared)

  def publication: Publication = Publishing(candidates)

object Sweeping:
  final case class Prepared(report: Report, candidates: Vector[Candidate])

  trait Publication:
    def publish(prepared: Prepared)(using Granted.LibraryWrite): Either[Problems, Report]

  final private class Publishing(candidates: CandidateService) extends Publication:
    def publish(prepared: Prepared)(using Granted.LibraryWrite): Either[Problems, Report] =
      if prepared.report.mode == Recheck.Mode.DryRun then Right(prepared.report)
      else
        for
          _ <- prepared.candidates.foldLeft[Either[Problems, Unit]](Right(()))((before, next) =>
            before.flatMap(_ => candidates.upsert(next).map(_ => ()))
          )
          _ <- prepared.report.watches.foldLeft[Either[Problems, Unit]](Right(()))((before, watch) =>
            before.flatMap(_ => candidates.record(watch).map(_ => ()))
          )
          current <- candidates.list(
            CandidateService
              .Asked(Some(prepared.report.goal), Candidate.State.New, Paging.Size(1), Candidate.Offset.start)
          )
        yield prepared.report
          .modify(_.unseen)
          .setTo(
            current.counts.find(_.state == Candidate.State.New).fold(Candidate.Count(0))(_.count)
          )

  trait Articles:
    def cited(article: Subject): Either[Problems, Vector[Citekey]]

  final class Known(citations: Map[Subject, Vector[Citekey]]) extends Articles:
    def cited(article: Subject): Either[Problems, Vector[Citekey]] = Right(citations.getOrElse(article, Vector.empty))

  type Most = Most.T
  object Most extends Newtype[Int, Pure]:
    extension (most: Most) def first[A](values: Vector[A]): Vector[A] = values.take(unwrap(most).max(0))

  type Lookback = Lookback.T
  object Lookback extends Newtype[Int, Pure]:
    extension (lookback: Lookback)
      def since(today: LocalDate): LocalDate = today.minusDays(unwrap(lookback).max(0).toLong)

  final case class Settings(
      indexes: Vector[Candidate.Index],
      lookback: Lookback,
      perWatch: Searching.Limit,
      sources: Most,
      authors: Most,
      storedAuthors: Most,
      abstractChars: Candidate.Abstract.Chars
  )
  final case class Report(
      goal: Worklist.Goal,
      watches: Vector[Candidate.Watch],
      found: Candidate.Count,
      added: Candidate.Count,
      again: Candidate.Count,
      skipped: Vector[(Skipped, Candidate.Count)],
      unseen: Candidate.Count,
      mode: Recheck.Mode
  )

  enum Skipped derives CanEqual:
    case NoDoi, Retracted, Known

  enum Problem extends KernelProblem derives CanEqual:
    case Missing(goal: Worklist.Goal)
    case GoalRequired
    def outcome: Outcome = this match
      case Missing(_)   => Outcome.NotFound
      case GoalRequired => Outcome.Usage

  final private case class Found(work: Work, by: Candidate.FoundBy)
  private object Found:
    final case class Merged(doi: Work.Doi, work: Work, by: Vector[Candidate.FoundBy])
    final case class Fresh(works: Vector[Merged], skipped: Vector[(Skipped, Candidate.Count)])
    def fresh(found: Vector[Found], known: Set[Work.Doi]): Fresh =
      val identified = found.flatMap(row => row.work.candidateDoi.map(_ -> row))
      val named = identified.filterNot(_._2.work.standing == Work.Standing.Retracted)
      val order = named.map(_._1).distinct
      Fresh(
        order.filterNot(known.contains).map { doi =>
          val rows = named.filter(_._1 == doi).map(_._2)
          Merged(
            doi,
            rows
              .map(_.work)
              .reduceOption((first, next) => Work.richer(first = first, next = next))
              .getOrElse(Work.empty(doi)),
            rows.map(_.by).distinct
          )
        },
        Vector(
          Skipped.NoDoi -> Candidate.Count.ofSize(found.filter(_.work.candidateDoi.isEmpty)),
          Skipped.Retracted -> Candidate.Count.ofSize(identified.filter(_._2.work.standing == Work.Standing.Retracted)),
          Skipped.Known -> Candidate.Count.ofSize(named.filter((doi, _) => known.contains(doi)))
        ).filterNot(_._2 == Candidate.Count(0))
      )

    def candidate(
        found: Merged,
        goal: Worklist.Goal,
        creator: Creator,
        now: Worklist.Time,
        settings: Settings
    ): Candidate =
      Candidate(
        Candidate.Id(0L),
        goal,
        Candidate.Doi.lift.carried(found.doi),
        found.work.title.fold(Candidate.Title.lift.carried(found.doi))(Candidate.Title.lift.carried(_)),
        found.work.year,
        settings.storedAuthors.first(found.work.authors).map(Candidate.Author.lift.carried(_)),
        found.work.venue.map(Candidate.Venue.lift.carried(_)),
        found.work.summary.map(Candidate.Abstract.shortened(_, settings.abstractChars)),
        if found.work.access == Work.Access.Open then Candidate.OpenAccess.Open else Candidate.OpenAccess.Closed,
        found.work.arxiv.map(Candidate.Arxiv.lift.carried(_)),
        found.by,
        Candidate.State.New,
        firstSeen = now,
        lastSeen = now,
        creator
      )
