package com.histmersion
package domain.research.data

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.research.articles.{Article, ArticleExchange, ArticlePlan}
import domain.research.stored.ResearchLine
import kernel.Newtype
import util.data.exchange.{
  Bundle,
  BundlePlan,
  Carried,
  Entry,
  Kind,
  MergePlanner,
  MergeRule,
  PlanMerge,
  PlanRelabels,
  PlanRules,
  PlanRun
}
import util.data.registry.Contribution
import util.database.SharedTransactor
import util.identity.Record
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException, JsonValueCodec}
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.atomic.AtomicReference

final class ResearchExchange(
    articles: ArticleExchange,
    shared: SharedTransactor,
    codec: Bundle.Codec,
    chunk: Bundle.Chunk
) extends Carried.Planned:
  import ResearchExchange.Text
  def owner: Contribution.Owner = ResearchProtocol.contribution.owner
  def entries: Vector[Entry] = ResearchProtocol.contribution.carried
  private def aliases: Entry.Name = Entry.Name("entities/article-aliases.ndjson")

  def detached(request: MergePlanner.Request): Either[Problems, PlanRules.Detached] =
    shared.readOnly(articles.snapshot).map(ResearchExchange.Captured(_))

  def materialized(request: MergePlanner.Request, detached: PlanRules.Detached): Either[Problems, PlanRun] =
    detached match
      case captured: ResearchExchange.Captured =>
        val snapshot = captured.snapshot
        for
          incoming <- read[ResearchLine.Article](request, Kind.Article.entry)
          incomingVersions <- read[ResearchLine.Version](request, Kind.ArticleVersion.entry)
          incomingAliases <- read[ResearchLine.Alias](request, aliases)
          run <- ResearchExchange.planned(
            local = ResearchExchange.Snapshot(
              snapshot.articles.map(ResearchLine.Article.of),
              snapshot.versions.map(value =>
                ResearchLine.Version.of(value, codec.sha256(Text.bytes(value.saved.version.body)))
              ),
              snapshot.aliases.map(ResearchLine.Alias.of),
              snapshot.versions.groupMap(_.articleUid)(value =>
                ArticlePlan.Version(
                  value.mark.uid,
                  value.saved.version.updated,
                  ArticlePlan.Text(value.saved.version.body, codec.sha256(Text.bytes(value.saved.version.body)))
                )
              )
            ),
            incoming = ResearchExchange.Snapshot(
              incoming,
              incomingVersions,
              incomingAliases,
              Map.empty,
              request.entries.filter(_.name == Kind.Article.entry).map(_.payload)
            ),
            codec
          )
          annotated <- read[ResearchLine.Annotation](request, ResearchLine.Annotation.entry).map(_.size)
        yield PlanRun.Passing(
          run,
          request.entries.filter(_.name == ResearchLine.Annotation.entry).take(annotated)
        )
      case _ => Left(NonEmptyVector.one(MergeRule.Set.Refused.UnexpectedSnapshot))

  private def read[A: JsonValueCodec](request: MergePlanner.Request, name: Entry.Name): Either[Problems, Vector[A]] =
    request.entries.filter(_.name == name).zipWithIndex.foldLeft[Either[Problems, Vector[A]]](Right(Vector.empty)) {
      (done, row) =>
        val (entry, index) = row
        for
          found <- done
          line <- Number.line(index + 1)
          _ <- checked(entries.find(_.name == name).get, entry.payload, line)
          _ <- codec.checked(entries.find(_.name == name).get, entry.payload, line)
          parsed <-
            try Right(readFromString[A](Text.raw(entry.payload)))
            catch case _: JsonReaderException => Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(name, line)))
        yield found :+ parsed
    }

  def metadata(scope: Bundle.Scope): Either[Problems, Carried.Metadata] = shared.readOnly {
    articles.changed(scope.since).map { snapshot =>
      val clocks = snapshot.articles.map(snapshot.touched) ++
        snapshot.versions.map(_.mark.updated) ++ snapshot.aliases
          .map(value => Bundle.Time.lift.carried(value.createdAt))
      Carried.Metadata(clocks.filter(at => Bundle.Time.newer(at, at, scope.since).nonEmpty).maxOption, None)
    }
  }

  def page(
      entry: Entry.Name,
      scope: Bundle.Scope,
      after: Option[Bundle.Cursor],
      size: Bundle.PageSize
  ): Either[Problems, Bundle.Page] =
    shared.readOnly {
      articles.changed(scope.since).flatMap { snapshot =>
        val rows =
          if entry == Kind.Article.entry then
            Some(
              snapshot.articles
                .filter(value =>
                  Bundle.Time.newer(value, Bundle.Time.lift.carried(value.updated), scope.since).nonEmpty
                )
                .map(value =>
                  Bundle.Row(
                    Text.cursor(value.uid.toString),
                    Text.payload(writeToString(ResearchLine.Article.of(value))),
                    Vector.empty
                  )
                )
            )
          else if entry == ResearchLine.Annotation.entry then
            Some(
              snapshot.articles
                .filter(value => Bundle.Time.newer(value, snapshot.touched(value), scope.since).nonEmpty)
                .map(value =>
                  Bundle.Row(
                    Text.cursor(value.uid.toString),
                    Text.payload(writeToString(ResearchLine.Annotation.of(value, snapshot))),
                    Vector.empty
                  )
                )
            )
          else if entry == Kind.ArticleVersion.entry then
            Some(
              snapshot.versions
                .filter(value => Bundle.Time.newer(value, value.mark.updated, scope.since).nonEmpty)
                .map { value =>
                  val bytes = Text.bytes(value.saved.version.body)
                  val digest = codec.sha256(bytes)
                  Bundle.Row(
                    Text.cursor(value.mark.uid.toString),
                    Text.payload(writeToString(ResearchLine.Version.of(value, digest))),
                    Vector(Bundle.Blob(digest, Count.bytes(bytes.size.toLong)))
                  )
                }
            )
          else if entry == aliases then
            Some(
              snapshot.aliases
                .filter(value =>
                  Bundle.Time.newer(value, Bundle.Time.lift.carried(value.createdAt), scope.since).nonEmpty
                )
                .map(value =>
                  Bundle.Row(
                    Bundle.Cursor.lift.carried(value.alias),
                    Text.payload(writeToString(ResearchLine.Alias.of(value))),
                    Vector.empty
                  )
                )
            )
          else None
        rows.toRight(NonEmptyVector.one(Bundle.Refused.UnexpectedEntry(entry))).map { found =>
          val selected =
            Bundle.PageSize.first(size, found.filter(row => after.forall(Bundle.Cursor.codepoint.lt(_, row.cursor))))
          Bundle.Page(selected, selected.lastOption.map(_.cursor).filter(_ => selected.size == Number.page(size)))
        }
      }
    }

  def checked(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Bundle.References] =
    def invalid: Problems = NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, line))
    try
      if entry.name == Kind.Article.entry then
        val value = readFromString[ResearchLine.Article](Text.raw(payload))
        for
          _ <- Article.Kind.of(value.kind).toRight(invalid)
          _ <- value.period.fold[Either[Problems, Unit]](Right(()))(_.model(entry.name, line).map(_ => ()))
          _ <- Either.cond(value.creator.forall(_.creator.nonEmpty), (), invalid)
        yield Bundle.References(Some(Bundle.Uid.lift.carried(value.uid)), Vector.empty, Vector.empty)
      else if entry.name == Kind.ArticleVersion.entry then
        val value = readFromString[ResearchLine.Version](Text.raw(payload))
        Either.cond(
          value.creator.forall(_.creator.nonEmpty),
          Bundle.References(
            Some(Bundle.Uid.lift.carried(value.uid)),
            Vector(Bundle.Uid.lift.carried(value.articleUid)),
            Vector(value.bodySha256)
          ),
          invalid
        )
      else if entry.name == aliases then
        val value = readFromString[ResearchLine.Alias](Text.raw(payload))
        Right(Bundle.References(None, Vector(Bundle.Uid.lift.carried(value.articleUid)), Vector.empty))
      else if entry.name == ResearchLine.Annotation.entry then
        val value = readFromString[ResearchLine.Annotation](Text.raw(payload))
        value
          .model(line)
          .map(_ => Bundle.References(None, Vector(Bundle.Uid.lift.carried(value.articleUid)), Vector.empty))
      else Left(NonEmptyVector.one(Bundle.Refused.UnexpectedEntry(entry.name)))
    catch case _: JsonReaderException => Left(invalid)

  def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, Option[A]] =
    shared.readOnly(articles.snapshot).flatMap { snapshot =>
      snapshot.versions.iterator
        .map(value => Text.bytes(value.saved.version.body))
        .find(bytes => codec.sha256(bytes) == blob.sha256) match
        case None        => Right(None)
        case Some(bytes) =>
          if Count.bytes(bytes.size.toLong) != blob.bytes then
            Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
          else
            val remaining = AtomicReference(bytes.grouped(Number.chunk(chunk)).toList)
            val input = new Bundle.Input:
              def next(): Either[Problems, Option[Bundle.Part]] =
                Right(remaining.getAndUpdate(_.drop(1)).headOption.map(Bundle.Part.from))
            work(input).map(Some(_))
    }

  private object Number extends Newtype[Int, Pure]:
    def line(value: Int): Either[Problems, Bundle.File.Lines] =
      Bundle.File.Lines.lift.parsed(carry(value)).left.map(_ => NonEmptyVector.one(Bundle.Refused.SizeExceeded))
    def page(value: Bundle.PageSize): Int = unwrap(lift.carried(value))
    def chunk(value: Bundle.Chunk): Int = unwrap(lift.carried(value))

  private object Count extends Newtype[Long, Pure]:
    def bytes(value: Long): Bundle.Bytes = Bundle.Bytes.lift
      .parsed(carry(value))
      .fold(refusal => throw IllegalStateException(refusal.toString), identity)

object ResearchExchange:
  final case class Snapshot(
      articles: Vector[ResearchLine.Article],
      versions: Vector[ResearchLine.Version],
      aliases: Vector[ResearchLine.Alias],
      history: Map[Id[Record], Vector[ArticlePlan.Version]],
      payloads: Vector[Bundle.Payload] = Vector.empty
  )

  def planned(local: Snapshot, incoming: Snapshot, codec: Bundle.Codec): Either[Problems, PlanRun] =
    val encoding = Encoding(
      codec,
      (incoming.articles ++ local.articles).map(article => article.uid -> article.creator.nonEmpty).toMap
    )
    def rows[A, B](values: Vector[A])(read: A => Either[Problems, B]): Either[Problems, Vector[B]] =
      values.foldLeft[Either[Problems, Vector[B]]](Right(Vector.empty))((done, value) =>
        for found <- done; next <- read(value) yield found :+ next
      )
    for
      left <- rows(local.articles)(encoding.articleLine)
      right <-
        if incoming.payloads.size == incoming.articles.size then
          rows(incoming.articles.zip(incoming.payloads))((value, raw) => encoding.articleLine(value, raw))
        else rows(incoming.articles)(encoding.articleLine)
      leftVersions <- rows(local.versions)(encoding.versionLine)
      rightVersions <- rows(incoming.versions)(encoding.versionLine)
    yield ResearchPlan(
      ResearchPlan.Sides(right = right, left = left),
      ResearchPlan.Sides(right = rightVersions, left = leftVersions),
      ResearchPlan.Sides(
        right = incoming.aliases.map(_.transformInto[ArticleExchange.Alias]),
        left = local.aliases.map(_.transformInto[ArticleExchange.Alias])
      ),
      local.history,
      encoding,
      right
    )

  final private case class Captured(snapshot: ArticleExchange.Snapshot) extends PlanRules.Detached
  final private case class Encoding(codec: Bundle.Codec, credited: Map[Id[Record], Boolean])
      extends ResearchPlan.Encoding:
    private def stamped(kind: Kind, payload: Bundle.Payload): Either[Problems, Bundle.Payload] =
      codec.stamped(
        ResearchProtocol.contribution.carried.find(_.record.contains(kind)).get,
        payload,
        Bundle.File.Lines(1)
      )
    def articleLine(value: ResearchLine.Article): Either[Problems, ResearchPlan.Row] =
      articleLine(value, Text.payload(writeToString(value)))
    def articleLine(value: ResearchLine.Article, raw: Bundle.Payload): Either[Problems, ResearchPlan.Row] =
      for
        payload <- stamped(Kind.Article, raw)
        model <- value.model(Bundle.File.Lines(1))
        revision <- readFromString[ResearchLine.Revision](Text.raw(payload)).rev.toRight(
          NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Article.entry, Bundle.File.Lines(1)))
        )
      yield ResearchPlan.Row(
        model,
        ArticlePlan.Text(model.body, codec.sha256(Text.bytes(model.body))),
        BundlePlan.Line(
          Kind.Article,
          foreign = value.uid,
          uid = value.uid,
          PlanRelabels.Label.lift.carried(value.slug),
          BundlePlan.Rev.lift.carried(revision),
          BundlePlan.Rev.lift.carried(revision),
          BundlePlan.Presence.Live,
          None,
          Vector.empty,
          payload
        )
      )
    def versionLine(value: ResearchLine.Version): Either[Problems, ResearchPlan.Version] =
      for
        _ <- value.versionOf.time.toRight(
          NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.ArticleVersion.entry, Bundle.File.Lines(1)))
        )
        payload <- stamped(Kind.ArticleVersion, Text.payload(writeToString(value)))
        row = readFromString[ResearchLine.Version](Text.raw(payload))
        revision <- row.rev.toRight(
          NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.ArticleVersion.entry, Bundle.File.Lines(1)))
        )
      yield ResearchPlan.Version(
        row.articleUid,
        row.bodySha256,
        BundlePlan.Line(
          Kind.ArticleVersion,
          foreign = row.uid,
          uid = row.uid,
          Text.label(row.articleUid),
          BundlePlan.Rev.lift.carried(revision),
          BundlePlan.Rev.lift.carried(revision),
          BundlePlan.Presence.Live,
          None,
          Vector(BundlePlan.Dependency(owner = row.uid, target = row.articleUid, BundlePlan.Requirement.Required)),
          payload
        )
      )
    def article(value: Article, template: BundlePlan.Line): Either[Problems, ResearchPlan.Row] =
      val creditedBefore = credited
        .getOrElse(value.uid, readFromString[ResearchLine.Article](Text.raw(template.payload)).creator.nonEmpty)
      articleLine(ResearchLine.Article.of(value).modify(_.creator).using(_.filter(_ => creditedBefore))).map(
        _.modify(_.line).using(line =>
          line
            .modify(_.foreign)
            .setTo(template.foreign)
            .modify(_.foreignRev)
            .setTo(template.foreignRev)
        )
      )
    def version(
        value: ResearchPlan.Version,
        uid: Id[Record],
        article: Id[Record]
    ): Either[Problems, ResearchPlan.Version] =
      val row = readFromString[ResearchLine.Version](Text.raw(value.line.payload))
        .modify(_.uid)
        .setTo(uid)
        .modify(_.articleUid)
        .setTo(article)
      versionLine(row).map(
        _.modify(_.line).using(line =>
          line.modify(_.foreign).setTo(value.line.foreign).modify(_.foreignRev).setTo(value.line.foreignRev)
        )
      )
    def alias(value: ArticleExchange.Alias): Either[Problems, PlanMerge.Entry] =
      val entry =
        ResearchProtocol.contribution.carried.find(_.name == Entry.Name("entities/article-aliases.ndjson")).get
      codec
        .stamped(entry, Text.payload(writeToString(ResearchLine.Alias.of(value))), Bundle.File.Lines(1))
        .map(PlanMerge.Entry(entry.name, _))

  private object Text extends Newtype[String, Pure]:
    def label(uid: Id[Record]): PlanRelabels.Label = PlanRelabels.Label.lift.carried(carry(uid.toString))
    def cursor(value: String): Bundle.Cursor = Bundle.Cursor.lift.carried(carry(value))
    def payload(value: String): Bundle.Payload = Bundle.Payload.lift.carried(carry(value))
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))
    def bytes(value: Article.Body): Vector[Byte] = unwrap(lift.carried(value)).getBytes(UTF_8).toVector
