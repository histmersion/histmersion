package com.histmersion
package domain.automation.approvals

import api.automation.approvals.Approval as Wire
import api.kernel.problem.Problem as WireProblem
import domain.automation.subjects.{AgentRun, Approval, OpenWork, Subject}
import domain.automation.workflows.ApprovalEffect
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.registry.{Answers, Caller, RequestedCreator}
import util.nonempty.NonEmptyVector
import util.runtime.Live

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonReaderException}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure

import java.nio.charset.StandardCharsets.UTF_8
import java.time.Clock
import java.util.Arrays
import java.util.Locale

final class ApprovalControllers(
    approvals: ApprovalService,
    proposals: ApprovalService.Proposals,
    runs: ApprovalService.Runs,
    effects: Vector[ApprovalEffect.Transactional],
    policy: Live[DecisionPolicy],
    limits: Live[ApprovalService.Limits],
    answers: Answers,
    outlook: ApprovalControllers.Outlook,
    clock: Clock
):
  import ApprovalControllers.*

  private val settlement: ApprovalService.Effects = ApprovalSettlement(proposals, effects, answers)

  def list(asked: Wire.Query): Either[Problems, Wire.Page] =
    (for
      state <- stateOf(asked.state)
      kinds <- words(asked.kind, supportedKinds, Problem.UnknownKind(_))
      by <- words(asked.decidedBy, Set("person", "auto", "autopilot"), Problem.UnknownActor(_))
      rows <- approvals.outlines
      contexts <- runs.facts(rows.flatMap(_.run).toSet)
      before <- cursor(asked.before, rows)
      upTo <- cursor(asked.upTo, rows)
      view = rows.map(row => outline(row, policy.current))
    yield
      def matching(row: Wire, except: String): Boolean =
        val context = row.runId.flatMap(run => contexts.get(AgentRun.Id.lift.carried(run)))
        val related = Vector(row.subject, row.citekey, row.target).flatten ++ context.toVector.flatMap(found =>
          Vector(found.goal, found.manager).flatten.map(Wire.Word.lift.carried(_))
        )
        (except == "state" || state.forall(_ == row.state.shown)) &&
        (except == "kind" || kinds.isEmpty || kinds(row.kind.shown)) &&
        (except == "decidedBy" || by.isEmpty || row.decidedBy.exists(value => by(value.shown))) &&
        asked.subject.forall(part =>
          related.exists(value => value.shown.toLowerCase(Locale.ROOT).contains(part.shown.toLowerCase(Locale.ROOT)))
        ) &&
        asked.goal.forall(goal =>
          row.subject.contains(goal) || context.exists(_.goal.contains(Subject.lift.carried(goal)))
        )
      val all = view.filter(matching(_, ""))
      val pageSize = ApprovalService.Size.count(
        ApprovalService.Size.bounded(
          asked.limit.map(ApprovalService.Size.lift.carried(_)),
          page = limits.current.page,
          most = limits.current.most
        )
      )
      def key(row: Wire): (Wire.At, Wire.Id) = (row.createdAt, row.id)
      val order = summon[Ordering[(Wire.At, Wire.Id)]]
      val bounded = all.filter(row =>
        before.forall(mark => order.lt(key(row), mark)) && upTo.forall(mark => order.gteq(key(row), mark))
      )
      val page = bounded.take(pageSize)
      val more = bounded.size > pageSize || upTo.nonEmpty && page.lastOption.exists(last =>
        all.exists(row => order.lt(key(row), key(last)))
      )
      approvals
        .chosen(page.map(row => Approval.Id.lift.carried(row.id)).toSet)
        .flatMap(records => pageOf(records, page, policy.current))
        .map(shown =>
          Wire.Page(
            approvals = shown,
            next = Option.when(more)(page.lastOption.map(_.id)).flatten,
            states = facets(view.filter(matching(_, "state")).map(_.state)),
            kinds = facets(view.filter(matching(_, "kind")).map(_.kind)),
            decidedBy = facets(view.filter(matching(_, "decidedBy")).flatMap(_.decidedBy))
          )
        )
    ).flatten

  def decide(id: Wire.Id, decision: Wire.Word, asked: Wire.Decision, caller: Caller)(using
      Granted[Permission.ResearchWrite]
  ): Either[Problems, Wire] =
    for
      chosen <- decisionOf(decision)
      creator <- RequestedCreator.of(caller)
      note = asked.note.map(value =>
        ApprovalService.Note.lift.carried(Text.of(value.shown.take(ApprovalService.Size.count(limits.current.note))))
      )
      record <- approvals.decide(Approval.Id.lift.carried(id), chosen, note)(settlement)(using
        summon[Granted[Permission.ResearchWrite]],
        creator
      )
      answer <- wire(record, policy.current)
    yield answer

  def digest: Either[Problems, Wire.Digest] =
    for
      found <- approvals.pending(ApprovalService.At.now(clock))
      held <- outlook.heldForPerson
      written <- outlook.lastWritten
      wait <- outlook.goalPlansWait
    yield
      val rows = found.filter(_.state == DecisionState.Open).map(row => outline(row.outline, policy.current))
      val groups =
        rows.groupBy(row => (row.kind, row.actor)).toVector.sortBy((key, _) => (key._1.shown, key._2.shown))
      Wire.Digest(
        heldForPerson = held,
        lastWritten = written,
        goalPlansWait = wait,
        at = Wire.At.lift.carried(ApprovalService.At.now(clock)),
        total = count(rows.size),
        kinds = groups.map { case ((kind, actor), found) =>
          Wire.Group(
            kind = kind,
            decidedBy = actor,
            count = count(found.size),
            oldest = found.map(_.createdAt).min,
            ids = found.sortBy(_.id).map(_.id),
            subjects = facets(found.flatMap(_.subject))
          )
        }
      )

  def decideAll(asked: Wire.Bulk, caller: Caller)(using
      Granted[Permission.ResearchWrite]
  ): Either[Problems, Wire.BulkResult] =
    for
      _ <- decisionOf(asked.decision)
      kinds <- words(asked.kind, supportedKinds, Problem.UnknownKind(_))
      ids = asked.ids.getOrElse(Vector.empty)
      _ <-
        if (kinds.nonEmpty || asked.subject.exists(_.shown.trim.nonEmpty) || ids.nonEmpty) && !asked.kind.exists(
            _.shown.trim.isEmpty
          )
        then Right(())
        else refused(Problem.EmptySelection)
      rows <- approvals.snapshot
      _ <- RequestedCreator.of(caller)
      selected = rows
        .filter(row =>
          row.state == DecisionState.Open && (kinds.isEmpty || kinds(Text.read(row.proposed.kind))) && asked.subject
            .forall(subject =>
              Subject.lift.carried(Text.of(subject.shown.trim)) == row.proposed.subject
            ) && (ids.isEmpty || ids
            .contains(Wire.Id.lift.carried(row.id)))
        )
        .sortBy(row => (row.created, row.id))
        .take(
          ApprovalService.Size.count(
            ApprovalService.Size.bounded(
              asked.limit.map(ApprovalService.Size.lift.carried(_)),
              page = limits.current.most,
              most = limits.current.most
            )
          )
        )
      attempts = selected.map { row =>
        val id = Wire.Id.lift.carried(row.id)
        id -> (if asked.dryRun.exists(_.shown == "true") then Right(())
               else
                 decide(id, asked.decision, Wire.Decision(asked.note), caller).flatMap { record =>
                   if record.state == Wire.Word("failed") then refused(Problem.EffectFailed(record.id, record.result))
                   else Right(())
                 })
      }
      remaining <- approvals.snapshot
    yield Wire.BulkResult(
      decision = asked.decision,
      dryRun = asked.dryRun.getOrElse(Wire.Flag(literal = false)),
      matched = count(selected.size),
      decided = attempts.collect { case (id, Right(_)) => id },
      failed = attempts.collect { case (id, Left(problems)) => Wire.Failure(id, problems.map(answers.wire)) },
      left = count(remaining.count(_.state == DecisionState.Open))
    )

object ApprovalControllers:
  trait Outlook:
    def heldForPerson: Either[Problems, Wire.Count]
    def lastWritten: Either[Problems, Option[Wire.At]]
    def goalPlansWait: Either[Problems, Option[Wire.Word]]

  object Outlook:
    def none: Outlook = new Outlook:
      def heldForPerson: Either[Problems, Wire.Count] = Right(Wire.Count(0))
      def lastWritten: Either[Problems, Option[Wire.At]] = Right(None)
      def goalPlansWait: Either[Problems, Option[Wire.Word]] = Right(None)

  private def supportedKinds: Set[String] =
    Set("status-change", "edge", "goal-plan", "article-publish", "article-filter", "article-plan", "hint-effect")

  enum Problem extends KernelProblem derives CanEqual:
    case UnknownState(word: Wire.Word)
    case UnknownKind(word: Wire.Word)
    case UnknownActor(word: Wire.Word)
    case UnknownDecision(word: Wire.Word)
    case EmptySelection
    case EffectFailed(id: Wire.Id, result: Option[Wire.Word])
    def outcome: Outcome = this match
      case EffectFailed(_, _)                                                                       => Outcome.Fault
      case UnknownState(_) | UnknownKind(_) | UnknownActor(_) | UnknownDecision(_) | EmptySelection => Outcome.Usage

  private type Text = Text.T
  private object Text extends Newtype[String, Pure]:
    private[ApprovalControllers] def precedes(one: Wire.Word, other: Wire.Word): Boolean =
      Arrays.compareUnsigned(read(one).getBytes(UTF_8), read(other).getBytes(UTF_8)) < 0
    private[ApprovalControllers] def of(text: String): Text = carry(text)
    private[ApprovalControllers] def read[A, C](value: A)(using source: Newtype.Lift[A, String, C]): String = unwrap(
      lift.carried(value)
    )

  private type Number = Number.T
  private object Number extends Newtype[Int, Pure]:
    private[ApprovalControllers] def of(value: Int): Number = carry(value)

  private def count(value: Int): Wire.Count = Wire.Count.lift.carried(Number.of(value))
  private def refused[A](problem: Problem): Either[Problems, A] = Left(NonEmptyVector.one(problem))
  private def stateOf(word: Option[Wire.Word]): Either[Problems, Option[String]] =
    word.map(_.shown.trim.toLowerCase(Locale.ROOT)).filter(_.nonEmpty) match
      case None                                                                => Right(Some(Wire.Word.open.shown))
      case Some("all")                                                         => Right(None)
      case Some(state) if Set("open", "approved", "rejected", "failed")(state) => Right(Some(state))
      case Some(state) => refused(Problem.UnknownState(Wire.Word.lift.carried(Text.of(state))))

  private def decisionOf(word: Wire.Word): Either[Problems, ApprovalService.Decision] =
    word.shown.trim.toLowerCase(Locale.ROOT) match
      case "approve" => Right(ApprovalService.Decision.Approve)
      case "reject"  => Right(ApprovalService.Decision.Reject)
      case _         => refused(Problem.UnknownDecision(word))

  private def words(
      word: Option[Wire.Word],
      allowed: Set[String],
      unknown: Wire.Word => Problem
  ): Either[Problems, Set[String]] =
    val values =
      word.toVector.flatMap(_.shown.split(",").toVector.map(_.trim.toLowerCase(Locale.ROOT))).filter(_.nonEmpty).toSet
    values.toVector.sorted
      .find(value => !allowed(value))
      .fold[Either[Problems, Set[String]]](Right(values))(value =>
        refused(unknown(Wire.Word.lift.carried(Text.of(value))))
      )

  private def cursor(
      id: Option[Wire.Id],
      rows: Vector[ApprovalService.Outline]
  ): Either[Problems, Option[(Wire.At, Wire.Id)]] = id match
    case None     => Right(None)
    case Some(id) =>
      rows
        .find(_.id == Approval.Id.lift.carried(id))
        .map(row => Some((Wire.At.lift.carried(row.created), id)))
        .toRight(NonEmptyVector.one(ApprovalService.Refused.Missing(Approval.Id.lift.carried(id))))

  private def facets(values: Vector[Wire.Word]): Vector[Wire.Facet] = values
    .foldLeft(Map.empty[Wire.Word, Int])((counts, value) => counts.updated(value, counts.getOrElse(value, 0) + 1))
    .toVector
    .sortWith((one, other) => one._2 > other._2 || one._2 == other._2 && Text.precedes(one = one._1, other = other._1))
    .map((value, size) => Wire.Facet(value, count(size)))

  private def wire(row: ApprovalService.Record, policy: DecisionPolicy): Either[Problems, Wire] =
    val payload = try Right(readFromString[Json](Text.read(row.proposed.payload)))
    catch case _: JsonReaderException => Left(NonEmptyVector.one(ApprovalService.Refused.Unreadable(row.id)))
    payload.map(json => framed(row.outline, policy, json))

  private def outline(row: ApprovalService.Outline, policy: DecisionPolicy): Wire = framed(row, policy, Json.Null)

  private def pageOf(
      rows: Vector[ApprovalService.Record],
      shown: Vector[Wire],
      policy: DecisionPolicy
  ): Either[Problems, Vector[Wire]] =
    val byId = rows.map(row => Wire.Id.lift.carried(row.id) -> row).toMap
    shown.foldLeft[Either[Problems, Vector[Wire]]](Right(Vector.empty))((before, row) =>
      for
        done <- before
        record <- byId
          .get(row.id)
          .toRight(NonEmptyVector.one(ApprovalService.Refused.Missing(Approval.Id.lift.carried(row.id))))
        view <- wire(record, policy)
      yield done :+ view
    )

  private def framed(row: ApprovalService.Outline, policy: DecisionPolicy, json: Json): Wire =
    def text(name: String): Option[Wire.Word] =
      json.asObject.flatMap(_(name)).flatMap(_.asString).map(value => Wire.Word.lift.carried(Text.of(value)))
    locally {
      val by = ApprovalService.Decider.of(row).map(decider => Wire.Word.lift.carried(decider.wire))
      val details = row.details
      Wire(
        id = Wire.Id.lift.carried(row.id),
        runId = row.run.map(Wire.Run.lift.carried(_)),
        seq = row.seq.map(Wire.Count.lift.carried(_)),
        kind = Wire.Word.lift.carried(row.kind),
        subject = Option.unless(
          row.kind == Approval.Kind("status-change") || row.kind == Approval.Kind("edge")
        )(Wire.Word.lift.carried(row.subject)),
        state = Wire.Word.lift.carried(row.state.wire),
        citekey = details.citekey.map(Wire.Word.lift.carried(_)),
        status = details.status.map(Wire.Word.lift.carried(_)),
        current = details.current.map(Wire.Word.lift.carried(_)),
        edgeKind = details.edgeKind.map(Wire.Word.lift.carried(_)),
        target = details.target.map(Wire.Word.lift.carried(_)),
        evidence = text("evidence").orElse(text("rationale")),
        quote = text("quote"),
        proposal = json,
        note = row.note.map(Wire.Word.lift.carried(_)),
        result = row.result.map(Wire.Word.lift.carried(_)),
        createdAt = Wire.At.lift.carried(row.created),
        decidedAt = row.decided.map(Wire.At.lift.carried(_)),
        creator = RequestedCreator.creation(row.creator),
        decidedBy = by,
        actor = if policy.actor(row.kind) == OpenWork.Actor.Agents then Wire.Word("autopilot")
        else Wire.Word("person"),
        decideBy = policy.deadline(row).map(Wire.At.lift.carried(_))
      )
    }

  def wire(problem: Problem): WireProblem =
    val (kind, text) = problem match
      case Problem.UnknownState(word)    => ("UnknownState", s"unknown approval state: ${word.shown}")
      case Problem.UnknownKind(word)     => ("UnknownKind", s"unknown approval kind: ${word.shown}")
      case Problem.UnknownActor(word)    => ("UnknownActor", s"unknown approval deciding actor: ${word.shown}")
      case Problem.UnknownDecision(word) =>
        ("UnknownDecision", s"unknown approval decision: ${word.shown}; approve or reject")
      case Problem.EmptySelection           => ("EmptySelection", "select a kind, subject or approval ids")
      case Problem.EffectFailed(id, result) =>
        ("EffectFailed", s"approval ${id.shown} failed: ${result.fold("the owner effect failed")(_.shown)}")
    WireProblem(
      WireProblem.Group("approval"),
      WireProblem.Case.lift.carried(Text.of(kind)),
      WireProblem.Text.lift.carried(Text.of(text))
    )
