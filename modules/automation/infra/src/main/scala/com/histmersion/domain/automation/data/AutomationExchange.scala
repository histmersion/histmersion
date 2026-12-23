package com.histmersion
package domain.automation.data

import domain.automation.goals.{GoalService, StoredGoal}
import domain.automation.stored.{GoalLine, QueueLine}
import domain.automation.subjects.{Goal, OpenWork, Subject}
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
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
  PlanQuestions,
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

import java.time.{Instant, ZoneOffset}
import java.time.format.DateTimeFormatter

final class AutomationExchange(
    goals: GoalService,
    queue: QueueService,
    references: AutomationReferences,
    shared: SharedTransactor,
    codec: Bundle.Codec
) extends Carried.Planned:
  import AutomationExchange.Text
  def owner: Contribution.Owner = AutomationProtocol.contribution.owner
  def entries: Vector[Entry] = AutomationProtocol.contribution.carried
  private def aliases: Entry.Name = Entry.Name("entities/goal-aliases.ndjson")

  private def resolved(chosen: Vector[StoredGoal]): Either[Problems, Map[(Goal.Link.Kind, Subject), Id[Record]]] =
    val links = chosen.flatMap(_.links)
    Goal.Link.Kind.values.toVector.foldLeft[Either[Problems, Map[(Goal.Link.Kind, Subject), Id[Record]]]](
      Right(Map.empty)
    ) { (done, kind) =>
      val refs = links.filter(_.kind == kind).map(_.ref).toSet
      if refs.isEmpty then done
      else
        done.flatMap(found =>
          references.uids(kind, refs).map(uids => found ++ uids.toVector.map(pair => (kind, pair._1) -> pair._2))
        )
    }

  private def linked(
      value: StoredGoal,
      uids: Map[(Goal.Link.Kind, Subject), Id[Record]]
  ): Vector[GoalLine.Link] = value.links.map { link =>
    val uid = uids.get((link.kind, link.ref))
    GoalLine.Link(
      link.kind.wire,
      if link.kind == Goal.Link.Kind.QueueItem then uid.fold(link.ref)(value => Text.subject(value.toString))
      else link.ref,
      uid,
      link.note,
      link.createdAt
    )
  }

  def detached(request: MergePlanner.Request): Either[Problems, PlanRules.Detached] = shared.readOnly {
    for
      state <- goals.snapshot
      uids <- resolved(state.goals)
      linkedGoals = state.goals.map(value => AutomationExchange.Captured.Goal(value, linked(value, uids)))
      items <- queue.snapshot
    yield AutomationExchange.Captured(linkedGoals, items, state.aliases)
  }

  def materialized(request: MergePlanner.Request, detached: PlanRules.Detached): Either[Problems, PlanRun] =
    detached match
      case captured: AutomationExchange.Captured =>
        for
          incomingGoals <- read[GoalLine](request, Kind.Goal.entry)
          incomingQueue <- read[QueueLine](request, Kind.QueueItem.entry)
          incomingAliases <- read[GoalLine.Alias](request, aliases)
          run <- AutomationExchange.planned(
            local = AutomationExchange.Snapshot(
              captured.goals.map(row => GoalLine.of(row.value, row.links)),
              captured.queue.map(QueueLine.of),
              captured.aliases.map(GoalLine.alias)
            ),
            incoming = AutomationExchange.Snapshot(incomingGoals, incomingQueue, incomingAliases),
            codec,
            unkept = unkept(request, Kind.Goal.entry, incomingGoals.map(line => Text.payload(writeToString(line)))) ++
              unkept(request, Kind.QueueItem.entry, incomingQueue.map(line => Text.payload(writeToString(line))))
          )
        yield run
      case _ => Left(NonEmptyVector.one(MergeRule.Set.Refused.UnexpectedSnapshot))

  private def unkept(
      request: MergePlanner.Request,
      name: Entry.Name,
      written: Vector[Bundle.Payload]
  ): Vector[PlanQuestions.Text] =
    request.entries
      .filter(_.name == name)
      .zip(written)
      .zipWithIndex
      .flatMap { (pair, index) =>
        Size
          .line(index + 1)
          .toOption
          .flatMap(line =>
            codec.unkept(entries.find(_.name == name).get, read = pair._1.payload, written = pair._2, line)
          )
          .map(_.note)
      }

  private def read[A: JsonValueCodec](request: MergePlanner.Request, name: Entry.Name): Either[Problems, Vector[A]] =
    request.entries.filter(_.name == name).zipWithIndex.foldLeft[Either[Problems, Vector[A]]](Right(Vector.empty)) {
      (done, row) =>
        val (entry, index) = row
        for
          found <- done
          line <- Size.line(index + 1)
          _ <- checked(entries.find(_.name == name).get, entry.payload, line)
          _ <- codec.checked(entries.find(_.name == name).get, entry.payload, line)
          parsed <-
            try Right(readFromString[A](Text.raw(entry.payload)))
            catch case _: JsonReaderException => Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(name, line)))
        yield found :+ parsed
    }

  private def rows(entry: Entry.Name, scope: Bundle.Scope): Either[Problems, Vector[(Bundle.Time, Bundle.Row)]] =
    shared.readOnly {
      if entry == Kind.Goal.entry then
        goals.snapshot.flatMap { state =>
          val chosen = state.goals.filter(value => Bundle.Time.newer(value, value.mark.updated, scope.since).nonEmpty)
          resolved(chosen).map(uids =>
            chosen.map(value =>
              value.mark.updated -> row(
                Text.cursor(value.mark.uid.toString),
                Text.payload(writeToString(GoalLine.of(value, linked(value, uids))))
              )
            )
          )
        }
      else if entry == Kind.QueueItem.entry then
        queue.snapshot.map(
          _.filter(value => Bundle.Time.newer(value, value.mark.updated, scope.since).nonEmpty).map(value =>
            value.mark.updated -> row(
              Text.cursor(value.mark.uid.toString),
              Text.payload(writeToString(QueueLine.of(value)))
            )
          )
        )
      else if entry == aliases then
        goals.snapshot.map(
          _.aliases
            .filter(value => Bundle.Time.newer(value, value.createdAt, scope.since).nonEmpty)
            .map(value =>
              value.createdAt -> row(
                Bundle.Cursor.lift.carried(value.alias),
                Text.payload(writeToString(GoalLine.alias(value)))
              )
            )
        )
      else Left(NonEmptyVector.one(Bundle.Refused.UnexpectedEntry(entry)))
    }

  def metadata(scope: Bundle.Scope): Either[Problems, Carried.Metadata] =
    traverse(entries)(entry => rows(entry.name, scope)).map(values =>
      Carried.Metadata(values.flatten.map(_._1).maxOption, None)
    )

  def page(
      entry: Entry.Name,
      scope: Bundle.Scope,
      after: Option[Bundle.Cursor],
      size: Bundle.PageSize
  ): Either[Problems, Bundle.Page] =
    rows(entry, scope).map { found =>
      val selected = Bundle.PageSize.first(
        size,
        found.map(_._2).filter(row => after.forall(Bundle.Cursor.codepoint.lt(_, row.cursor)))
      )
      Bundle.Page(selected, selected.lastOption.map(_.cursor).filter(_ => selected.size == Size.raw(size)))
    }

  def checked(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Bundle.References] =
    try
      if entry.name == Kind.Goal.entry then
        val value = readFromString[GoalLine](Text.raw(payload))
        value
          .model(line)
          .map(_ =>
            Bundle.References(
              Some(Bundle.Uid.lift.carried(value.uid)),
              (value.parentUid.toVector ++ value.links.toVector.flatten.flatMap(_.refUid))
                .map(Bundle.Uid.lift.carried(_)),
              Vector.empty
            )
          )
      else if entry.name == Kind.QueueItem.entry then
        val value = readFromString[QueueLine](Text.raw(payload))
        value.model
          .toRight(NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, line)))
          .map(_ => Bundle.References(Some(Bundle.Uid.lift.carried(value.uid)), Vector.empty, Vector.empty))
      else if entry.name == aliases then
        val value = readFromString[GoalLine.Alias](Text.raw(payload))
        Right(Bundle.References(None, Vector(Bundle.Uid.lift.carried(value.goalUid)), Vector.empty))
      else Left(NonEmptyVector.one(Bundle.Refused.UnexpectedEntry(entry.name)))
    catch case _: JsonReaderException => Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, line)))

  def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, Option[A]] =
    val _ = (blob, work)
    Right(None)

  private def row(cursor: Bundle.Cursor, payload: Bundle.Payload): Bundle.Row =
    Bundle.Row(cursor, payload, Vector.empty)
  private def traverse[A, B](values: Vector[A])(read: A => Either[Problems, B]): Either[Problems, Vector[B]] =
    val found = values.map(read)
    NonEmptyVector.from(found.flatMap(_.left.toOption.toVector.flatMap(_.toVector))).toLeft(found.flatMap(_.toOption))
  private object Size extends Newtype[Int, Pure]:
    def raw(value: Bundle.PageSize): Int = unwrap(lift.carried(value))
    def line(value: Int): Either[Problems, Bundle.File.Lines] =
      Bundle.File.Lines.lift.parsed(carry(value)).left.map(_ => NonEmptyVector.one(Bundle.Refused.SizeExceeded))

object AutomationExchange:
  final case class Snapshot(goals: Vector[GoalLine], queue: Vector[QueueLine], aliases: Vector[GoalLine.Alias])

  def planned(
      local: Snapshot,
      incoming: Snapshot,
      codec: Bundle.Codec,
      unkept: Vector[PlanQuestions.Text] = Vector.empty
  ): Either[Problems, PlanRun] =
    val encoding = Encoding(codec, local.goals ++ incoming.goals, local.queue ++ incoming.queue)
    def rows[A, B](values: Vector[A])(read: A => Either[Problems, B]): Either[Problems, Vector[B]] =
      values.foldLeft[Either[Problems, Vector[B]]](Right(Vector.empty))((done, value) =>
        for found <- done; next <- read(value) yield found :+ next
      )
    for
      localGoals <- rows(local.goals)(encoding.goalLine)
      localQueue <- rows(local.queue)(encoding.queueLine)
      rightGoals <- rows(incoming.goals)(encoding.goalLine)
      rightQueue <- rows(incoming.queue)(encoding.queueLine)
    yield AutomationPlan(
      AutomationPlan.Sides(right = rightGoals, left = localGoals),
      AutomationPlan.Sides(right = rightQueue, left = localQueue),
      AutomationPlan.Sides(
        right = incoming.aliases.map(_.transformInto[StoredGoal.Alias]),
        left = local.aliases.map(_.transformInto[StoredGoal.Alias])
      ),
      encoding,
      unkept = unkept
    )

  final private case class Captured(
      goals: Vector[Captured.Goal],
      queue: Vector[QueueItem],
      aliases: Vector[StoredGoal.Alias]
  ) extends PlanRules.Detached

  private object Captured:
    final case class Goal(value: StoredGoal, links: Vector[GoalLine.Link])

  final private case class Encoding(codec: Bundle.Codec, templates: Vector[GoalLine], queueTemplates: Vector[QueueLine])
      extends AutomationPlan.Encoding:
    private def stamped(kind: Kind, payload: Bundle.Payload): Either[Problems, Bundle.Payload] =
      codec.stamped(
        AutomationProtocol.contribution.carried.find(_.record.contains(kind)).get,
        payload,
        Bundle.File.Lines(1)
      )

    def goalLine(value: GoalLine): Either[Problems, AutomationPlan.GoalRow] =
      for
        payload <- stamped(Kind.Goal, Text.payload(writeToString(value)))
        row = readFromString[GoalLine](Text.raw(payload))
        model <- row.model(Bundle.File.Lines(1))
        revision <- row.rev.toRight(
          NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Goal.entry, Bundle.File.Lines(1)))
        )
      yield
        val links =
          model.links.zip(row.links.toVector.flatten).map((value, raw) => AutomationPlan.Link(value, raw.refUid))
        val dependencies = model.parentUid.toVector.map(uid =>
          BundlePlan.Dependency(owner = model.mark.uid, target = uid, BundlePlan.Requirement.Optional)
        )
        AutomationPlan.GoalRow(
          model,
          links,
          BundlePlan.Line(
            Kind.Goal,
            foreign = row.uid,
            uid = row.uid,
            PlanRelabels.Label.lift.carried(row.slug),
            BundlePlan.Rev.lift.carried(revision),
            BundlePlan.Rev.lift.carried(revision),
            BundlePlan.Presence.Live,
            None,
            dependencies,
            payload
          )
        )

    def queueLine(value: QueueLine): Either[Problems, AutomationPlan.QueueRow] =
      for
        payload <- stamped(Kind.QueueItem, Text.payload(writeToString(value)))
        row = readFromString[QueueLine](Text.raw(payload))
        model <- row.model.toRight(
          NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.QueueItem.entry, Bundle.File.Lines(1)))
        )
        revision <- row.rev.toRight(
          NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.QueueItem.entry, Bundle.File.Lines(1)))
        )
      yield AutomationPlan.QueueRow(
        model,
        BundlePlan.Line(
          Kind.QueueItem,
          foreign = row.uid,
          uid = row.uid,
          Text.label(row.text),
          BundlePlan.Rev.lift.carried(revision),
          BundlePlan.Rev.lift.carried(revision),
          BundlePlan.Presence.Live,
          None,
          Vector.empty,
          payload
        )
      )

    def goal(
        value: StoredGoal,
        links: Vector[AutomationPlan.Link],
        template: BundlePlan.Line
    ): Either[Problems, AutomationPlan.GoalRow] =
      val carried = links.map(link =>
        link.value
          .into[GoalLine.Link]
          .withFieldComputed(_.kind, _.kind.wire)
          .withFieldConst(_.refUid, link.uid)
          .transform
      )
      val previous =
        templates.find(_.uid == value.mark.uid).getOrElse(readFromString[GoalLine](Text.raw(template.payload)))
      val created = if previous.createdAt.time.contains(value.createdAt) then previous.createdAt
      else GoalLine.CreatedAt.of(value.createdAt)
      goalLine(
        GoalLine
          .of(value, carried)
          .modify(_.creator)
          .using(_.filter(_ => previous.creator.nonEmpty))
          .modify(_.createdAt)
          .setTo(created)
      ).map(
        _.modify(_.line).using(line =>
          line
            .modify(_.foreign)
            .setTo(template.foreign)
            .modify(_.foreignRev)
            .setTo(template.foreignRev)
        )
      )

    def queued(value: QueueItem, template: BundlePlan.Line): Either[Problems, AutomationPlan.QueueRow] =
      val previous =
        queueTemplates.find(_.uid == value.mark.uid).getOrElse(readFromString[QueueLine](Text.raw(template.payload)))
      val created = if previous.createdAt.time.contains(value.createdAt) then previous.createdAt
      else QueueLine.Time.of(value.createdAt)
      val done =
        value.doneAt.map(time => previous.doneAt.filter(_.time.contains(time)).getOrElse(QueueLine.Time.of(time)))
      queueLine(
        QueueLine
          .of(value)
          .modify(_.creator)
          .using(_.filter(_ => previous.creator.nonEmpty))
          .modify(_.createdAt)
          .setTo(created)
          .modify(_.doneAt)
          .setTo(done)
      ).map(
        _.modify(_.line).using(line =>
          line
            .modify(_.foreign)
            .setTo(template.foreign)
            .modify(_.foreignRev)
            .setTo(template.foreignRev)
        )
      )

    def alias(value: StoredGoal.Alias): Either[Problems, PlanMerge.Entry] =
      val entry = AutomationProtocol.contribution.carried.find(_.name == Entry.Name("entities/goal-aliases.ndjson")).get
      codec
        .stamped(entry, Text.payload(writeToString(GoalLine.alias(value))), Bundle.File.Lines(1))
        .map(PlanMerge.Entry(entry.name, _))
    def approved(value: StoredGoal): Vector[PlanQuestions.Text] = value.planApprovedAt.toVector.map(Text.approved)
    def plans(left: StoredGoal, right: StoredGoal): Vector[PlanQuestions.Field] = Vector(
      PlanQuestions
        .Field(PlanQuestions.Text("plan"), left = left.plan.map(Text.plan), right = right.plan.map(Text.plan)),
      PlanQuestions.Field(
        PlanQuestions.Text("approved"),
        left = left.planApprovedAt.map(Text.time),
        right = right.planApprovedAt.map(Text.time)
      )
    )

  private object Moment extends Newtype[Instant, Pure]:
    def written(value: Bundle.Time): String = DateTimeFormatter
      .ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSSSS'Z'")
      .withZone(ZoneOffset.UTC)
      .format(unwrap(lift.carried(value)))
  private object Text extends Newtype[String, Pure]:
    def label(value: QueueItem.Text): PlanRelabels.Label =
      PlanRelabels.Label.lift.carried(carry(unwrap(lift.carried(value)).take(60)))
    def subject(value: String): Subject = Subject.lift.carried(carry(value))
    def cursor(value: String): Bundle.Cursor = Bundle.Cursor.lift.carried(carry(value))
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))
    def payload(value: String): Bundle.Payload = Bundle.Payload.lift.carried(carry(value))
    def approved(value: Bundle.Time): PlanQuestions.Text =
      PlanQuestions.Text.lift.carried(carry(s"approved ${Moment.written(value)}"))
    def time(value: Bundle.Time): PlanQuestions.Text = PlanQuestions.Text.lift.carried(carry(Moment.written(value)))
    def plan(value: OpenWork.Plan): PlanQuestions.Text =
      val rationale = unwrap(lift.carried(value.rationale)).trim.replaceAll("\\s+", " ")
      val clipped = if rationale.length <= 160 then rationale else rationale.take(159) + "…"
      val lines = Vector(
        Option.when(clipped.nonEmpty)(clipped),
        Option.when(value.subGoals.nonEmpty)(
          s"sub-goals: ${value.subGoals.map(row => unwrap(lift.carried(row.slug))).mkString(", ")}"
        ),
        Option.when(value.queries.nonEmpty)(
          s"queries: ${value.queries.map(row => unwrap(lift.carried(row))).mkString("; ")}"
        ),
        Option.when(value.works.nonEmpty)(s"${value.works.size} ${if value.works.size == 1 then "work" else "works"}")
      ).flatten
      PlanQuestions.Text.lift.carried(carry(lines.mkString(" · ")))
