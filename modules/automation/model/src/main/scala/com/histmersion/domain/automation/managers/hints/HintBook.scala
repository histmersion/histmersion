package com.histmersion
package domain.automation.managers.hints

import domain.automation.approvals.ApprovalService
import domain.automation.managers.{Manager, ManagerService}
import domain.automation.subjects.{AgentRun, Approval, Subject}
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.creator.Creator
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.database.SharedTransactor
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

final class HintBook(
    managers: ManagerService,
    approvals: ApprovalService,
    kinds: Vector[ManagerKindDefinition],
    facets: HintEffect.Facets,
    codec: HintBook.Codec,
    transaction: SharedTransactor
):
  def add(asked: HintBook.Asked)(using Creator): Either[Problems, HintBook.Added] =
    transaction.atomically {
      for
        manager <- managers.found(asked.manager)
        item <- asked.item.fold[Either[Problems, Option[Manager.Item]]](Right(None))(id =>
          owned(manager, id).map(Some(_))
        )
        effect <- asked.effect.fold[Either[Problems, Option[(ManagerKindDefinition, Manager.Hint.Effect)]]](
          Right(None)
        )(found =>
          kindOf(manager).flatMap(kind =>
            HintEffect.checked(found, asked.by, kind, item.map(_.target)).map(checked => Some(kind -> checked))
          )
        )
        hint <- managers.hinted(
          Manager.Hint.Written(
            manager = manager.id,
            item = item.map(_.id),
            text = asked.text,
            effect = effect.filter(_ => asked.by == HintEffect.By.Person).map(_._2),
            author = asked.author,
            standing = asked.standing
          )
        )
        outcome <- effect match
          case None                                                => Right(HintBook.Effected.Noted)
          case Some((_, found)) if asked.by == HintEffect.By.Model =>
            proposed(
              HintBook.Proposal(manager.id, hint.id, hint.text, found, asked.author, HintProposals.Why.none),
              None
            )
              .map(record => HintBook.Effected.Proposed(record.id))
          case Some((kind, found)) => applied(manager, kind, hint, found).map(HintBook.Effected.Applied(_))
        _ <- managers.appended(
          Manager.Event.Written(manager.id, item.map(_.id), None, Manager.Event.Kind.Hinted, Words.added(hint, outcome))
        )
      yield HintBook.Added(hint, outcome)
    }

  def proposed(proposal: HintBook.Proposal, run: Option[AgentRun.Id])(using
      Creator
  ): Either[Problems, ApprovalService.Record] =
    approvals.open(
      ApprovalService.Proposed(
        kind = HintBook.kind,
        subject = Subject.lift.rewrapped(proposal.manager),
        run = run,
        seq = None,
        payload = codec.payload(proposal)
      )
    )

  def approved(record: ApprovalService.Record): Either[Problems, HintBook.Applied] =
    for
      proposal <- codec.read(record)
      manager <- managers.found(proposal.manager)
      hint <- managers.hint(proposal.hint)
      _ <-
        if hint.manager != manager.id then refused(HintEffect.Refused.Elsewhere(hint.id, manager.id))
        else if hint.retired.nonEmpty then refused(HintEffect.Refused.Retired(hint.id))
        else Right(())
      kind <- kindOf(manager)
      item <- hint.item.fold[Either[Problems, Option[Manager.Item]]](Right(None))(id => managers.item(id).map(Some(_)))
      effect <- HintEffect.checked(proposal.effect, HintEffect.By.Model, kind, item.map(_.target))
      count <- applied(manager, kind, hint, effect)
      _ <- managers.effected(hint.id, effect)
      _ <- managers.appended(
        Manager.Event
          .Written(manager.id, hint.item, None, Manager.Event.Kind.Hinted, Words.approved(hint, effect, count))
      )
    yield HintBook.Applied(hint.id, effect, count)

  def retired(manager: Manager.Id, hint: Manager.Hint.Id): Either[Problems, Manager.Hint] =
    transaction.atomically {
      for
        found <- managers.hint(hint)
        _ <- if found.manager == manager then Right(()) else refused(HintEffect.Refused.Elsewhere(hint, manager))
        gone <- managers.retired(hint)
        _ <- managers.appended(
          Manager.Event.Written(manager, gone.item, None, Manager.Event.Kind.Hinted, Words.retired(gone))
        )
      yield gone
    }

  private def kindOf(manager: Manager): Either[Problems, ManagerKindDefinition] =
    kinds.find(_.kind == manager.kind).toRight(NonEmptyVector.one(HintBook.Refused.Unknown(manager.id, manager.kind)))

  private def owned(manager: Manager, id: Manager.Item.Id): Either[Problems, Manager.Item] =
    managers
      .item(id)
      .flatMap(item =>
        if item.manager == manager.id then Right(item)
        else Left(NonEmptyVector.one(ManagerService.Refused.MissingItem(id)))
      )

  private def applied(
      manager: Manager,
      kind: ManagerKindDefinition,
      hint: Manager.Hint,
      effect: Manager.Hint.Effect
  ): Either[Problems, HintBook.Count] =
    for
      open <- managers.items(manager.id, Set(Manager.Item.Status.Pending, Manager.Item.Status.Held))
      named =
        effect.tag.nonEmpty || effect.topic.nonEmpty || effect.goal.nonEmpty
      found <- if named then facets.of(open.map(_.target)) else Right(Map.empty)
      done <- HintEffect
        .steps(effect, hint, open, found)
        .foldLeft[Either[Problems, Int]](Right(0)) { (before, step) =>
          before.flatMap(count => performed(manager, kind, hint, step).map(moved => count + moved))
        }
    yield HintBook.Count.of(done)

  private def performed(
      manager: Manager,
      kind: ManagerKindDefinition,
      hint: Manager.Hint,
      step: HintEffect.Step
  ): Either[Problems, Int] = step match
    case HintEffect.Step.Raise(item, priority) =>
      managers
        .transition(
          item.id,
          item.status,
          Manager.Item.Change.of(item).modify(_.priority).setTo(priority),
          Manager.Item.Status.Move.Proceed
        )
        .map(_ => 1)
    case HintEffect.Step.Hold(item, hold) =>
      held(item, hold).map(_ => 1)
    case HintEffect.Step.Skip(item) =>
      managers
        .transition(
          item.id,
          item.status,
          Manager.Item.Change
            .of(item)
            .modify(_.status)
            .setTo(Manager.Item.Status.Stopped)
            .modify(_.hold)
            .setTo(None)
            .modify(_.outcome)
            .setTo(Some(Words.skipped(hint))),
          Manager.Item.Status.Move.Proceed
        )
        .map(_ => 1)
    case HintEffect.Step.Add(target, priority, hold) =>
      kind.items.headOption.fold[Either[Problems, Int]](Right(0)) { first =>
        kind.target(first.name, target).toOption.fold[Either[Problems, Int]](Right(0)) { checked =>
          managers
            .add(
              Manager.Item.Added(
                Manager.Item.Key(manager.id, first.name, checked),
                priority,
                None,
                Manager.Item.State.empty,
                Manager.Item.Origin.Hint
              )
            )
            .flatMap { item =>
              hold match
                case Some(found) if item.status == Manager.Item.Status.Pending => held(item, found).map(_ => 1)
                case Some(_)                                                   => Right(0)
                case None                                                      => Right(1)
            }
        }
      }
    case HintEffect.Step.Configure(config) =>
      managers
        .configured(
          manager.id,
          Manager.Config.merged(base = manager.config, over = config),
          manager.cron,
          manager.nextTick
        )
        .map(_ => 1)

  private def held(item: Manager.Item, hold: Manager.Item.Hold): Either[Problems, Manager.Item] =
    managers.transition(
      item.id,
      item.status,
      Manager.Item.Change.of(item).modify(_.status).setTo(Manager.Item.Status.Held).modify(_.hold).setTo(Some(hold)),
      Manager.Item.Status.Move.Proceed
    )

  private def refused[A](problem: Problem): Either[Problems, A] = Left(NonEmptyVector.one(problem))

  private object Words extends Newtype[String, Pure]:
    private[HintBook] def added(hint: Manager.Hint, outcome: HintBook.Effected): Manager.Event.Text =
      val standing = if hint.standing == Manager.Hint.Standing.Standing then "standing" else "once"
      val what = outcome match
        case HintBook.Effected.Noted              => ""
        case HintBook.Effected.Applied(count)     => s" — applied to ${HintBook.Count.text(count)} item(s)"
        case HintBook.Effected.Proposed(approval) =>
          s" — proposed: approval #${Ids.text(approval)} waits for a person"
      event(s"hint #${Ids.hint(hint.id)} ($standing): ${unwrap(lift.carried(hint.text)).take(300)}$what")

    private[HintBook] def approved(
        hint: Manager.Hint,
        effect: Manager.Hint.Effect,
        count: HintBook.Count
    ): Manager.Event.Text =
      event(
        s"hint #${Ids.hint(hint.id)}: the proposed ${unwrap(lift.carried(effect.action))} approved by a person — " +
          s"${HintBook.Count.text(count)} change(s)"
      )

    private[HintBook] def retired(hint: Manager.Hint): Manager.Event.Text =
      event(s"hint #${Ids.hint(hint.id)} retired")

    private[HintBook] def skipped(hint: Manager.Hint): Manager.Item.Outcome =
      Manager.Item.Outcome.lift.carried(carry(s"skipped (hint #${Ids.hint(hint.id)})"))

    private def event(text: String): Manager.Event.Text = Manager.Event.Text.lift.carried(carry(text))

  private object Ids extends Newtype[Long, Pure]:
    private[HintBook] def hint(id: Manager.Hint.Id): String = unwrap(lift.carried(id)).toString
    private[HintBook] def text(id: Approval.Id): String = unwrap(lift.carried(id)).toString

object HintBook:
  def kind: Approval.Kind = Approval.Kind("hint-effect")

  final case class Asked(
      manager: Manager.Id,
      text: Manager.Hint.Text,
      item: Option[Manager.Item.Id],
      effect: Option[Manager.Hint.Effect],
      standing: Manager.Hint.Standing,
      author: Manager.Hint.Author,
      by: HintEffect.By
  ) derives CanEqual

  enum Effected derives CanEqual:
    case Noted
    case Applied(count: Count)
    case Proposed(approval: Approval.Id)

  final case class Added(hint: Manager.Hint, outcome: Effected) derives CanEqual

  final case class Applied(hint: Manager.Hint.Id, effect: Manager.Hint.Effect, count: Count) derives CanEqual

  final case class Proposal(
      manager: Manager.Id,
      hint: Manager.Hint.Id,
      text: Manager.Hint.Text,
      effect: Manager.Hint.Effect,
      by: Manager.Hint.Author,
      why: HintProposals.Why
  ) derives CanEqual

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[hints] def of(count: Int): Count = carry(count.max(0))
    private[hints] def text(count: Count): String = unwrap(count).toString

  trait Codec:
    def read(record: ApprovalService.Record): Either[Problems, Proposal]
    def payload(proposal: Proposal): ApprovalService.Payload

  enum Refused extends Problem derives CanEqual:
    case Unknown(manager: Manager.Id, kind: ManagerKindDefinition.Kind)

    def outcome: Outcome = Outcome.Fault
