package com.histmersion
package domain.automation.worklists

import api.automation.worklists.{QueueImport, QueueImported, QueueItem as WireItem}
import api.kernel.Markdown
import api.kernel.creator.Creation
import domain.automation.goals.GoalService
import domain.automation.subjects.Goal
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import operations.registry.{Caller, RequestedCreator}
import util.data.exchange.Bundle
import util.nonempty.NonEmptyVector

final class QueueControllers(
    queues: QueueService,
    goals: GoalService,
    acquisitions: QueueControllers.Acquisitions,
    pages: QueueControllers.Pages
):
  def exported(list: QueueImported.List): Either[Problems, Markdown] =
    for
      known <- QueueControllers.listed(list)
      items <- queues.listed(known)
    yield Markdown.lift.carried(QueueFile.of(known, items).text)

  def imported(list: QueueImported.List, request: QueueImport, creator: Creator)(using
      Granted.ResearchWrite
  ): Either[Problems, QueueImported] =
    given Creator = creator
    val mode =
      if request.replace.contains(QueueImport.Replace(literal = false)) then QueueFile.Mode.Merge
      else QueueFile.Mode.Replace
    for
      known <- QueueControllers.listed(list)
      counted <- queues.replace(QueueFile.parsed(known, QueueFile.Text.lift.carried(request.text)), mode)
    yield QueueImported(
      list = QueueImported.List.lift.carried(known.wire),
      items = QueueImported.Count.lift.rewrapped(counted.items),
      notes = QueueImported.Count.lift.rewrapped(counted.notes),
      replaced = QueueImported.Count.lift.rewrapped(counted.replaced)
    )

  def list(
      list: QueueImported.List,
      all: Option[WireItem.All],
      goal: Option[WireItem.Goal],
      job: Option[WireItem.Job],
      limit: Option[WireItem.Limit],
      before: Option[WireItem.Id]
  ): Either[Problems, WireItem.Listing] =
    val breadth = if all.contains(WireItem.All(literal = true)) then QueueItem.Breadth.All else QueueItem.Breadth.Open
    for
      known <- QueueControllers.kept(list)
      scope <- job.flatMap(asked => QueueItem.Job.stated(QueueItem.Job.lift.carried(asked))) match
        case Some(found) => Right(QueueItem.Scope.ForJob(found))
        case None        =>
          goal.flatMap(asked => Goal.Slug.stated(Goal.Slug.lift.carried(asked))) match
            case Some(slug) => goals.queueLinks(slug).map(QueueItem.Scope.ForGoal(slug, _, breadth))
            case None       => Right(QueueItem.Scope.Listed(breadth))
      paged <- scope match
        case QueueItem.Scope.Listed(_) if known == QueueItem.List.Log || limit.nonEmpty || before.nonEmpty =>
          queues.paged(
            known,
            QueueItem.Page(
              breadth = breadth,
              size = Paging.Size.capped(
                size = Paging.Asked.size(limit.map(Paging.Asked.lift.carried(_)), pages.size),
                maximum = pages.most
              ),
              before = before.map(QueueItem.Id.lift.carried(_))
            )
          )
        case QueueItem.Scope.Listed(_) | QueueItem.Scope.ForGoal(_, _, _) | QueueItem.Scope.ForJob(_) =>
          queues.scoped(known, scope).map(QueueItem.Paged(_, None))
      related <- goals.worklist(paged.items)
    yield WireItem.Listing(
      list = QueueImported.List.lift.carried(known.wire),
      items = paged.items.map(QueueControllers.wire),
      checks = Vector.empty,
      goals = QueueControllers.goalsOf(paged.items, related),
      older = paged.older.map(WireItem.Id.lift.carried(_))
    )

  def add(list: QueueImported.List, asked: WireItem.Add, caller: Caller): Either[Problems, WireItem] =
    for
      known <- QueueControllers.kept(list)
      creator <- RequestedCreator.of(caller, Creation.Requested(createdBy = asked.createdBy, via = asked.via))
      status <- asked.status.fold(Right(None))(QueueControllers.status).map(_.getOrElse(QueueItem.Status.Open))
      added <- queues.addition(
        QueueItem.Addition(
          list = known,
          text = QueueItem.Text.lift.carried(asked.text),
          topic = asked.topic.map(QueueItem.Topic.lift.carried(_)),
          status = status,
          reason = asked.reason.map(QueueItem.Reason.lift.carried(_)),
          createdAt = asked.createdAt.map(Bundle.Time.lift.carried(_)),
          goal = asked.goal.map(Goal.Slug.lift.carried(_)),
          job = asked.job.map(QueueItem.Job.lift.carried(_))
        )
      )(using creator)
    yield QueueControllers.wire(added)

  def patch(id: WireItem.Id, asked: WireItem.Patch, caller: Caller): Either[Problems, WireItem] =
    for
      creator <- RequestedCreator.of(caller)
      patch <- QueueControllers.patch(asked)
      known = QueueItem.Id.lift.carried(id)
      changed <- acquisitions
        .patched(known, patch, caller)
        .getOrElse(queues.patched(known, patch)(using creator).map(QueueControllers.wire))
    yield changed

  def delete(id: WireItem.Id, caller: Caller): Either[Problems, WireItem] =
    for
      creator <- RequestedCreator.of(caller)
      known = QueueItem.Id.lift.carried(id)
      gone <- acquisitions
        .removed(known, caller)
        .getOrElse(queues.removed(known)(using creator).map(QueueControllers.wire))
    yield gone

object QueueControllers:
  trait Acquisitions:
    def patched(id: QueueItem.Id, patch: QueueItem.Patch, caller: Caller): Option[Either[Problems, WireItem]]
    def removed(id: QueueItem.Id, caller: Caller): Option[Either[Problems, WireItem]]

  object Acquisitions:
    def none: Acquisitions = new Acquisitions:
      def patched(id: QueueItem.Id, patch: QueueItem.Patch, caller: Caller): Option[Either[Problems, WireItem]] =
        None
      def removed(id: QueueItem.Id, caller: Caller): Option[Either[Problems, WireItem]] = None

  final case class Pages(size: Paging.Size, most: Paging.Size)

  enum Problem extends KernelProblem derives CanEqual:
    case UnknownList(list: QueueImported.List)
    case AcquisitionList
    case UnknownStatus(word: WireItem.Status)
    case UnknownActor(word: WireItem.Actor)

    def outcome: Outcome = Outcome.Usage

  private def listed(list: QueueImported.List): Either[Problems, QueueItem.List] =
    QueueItem.List
      .read(QueueItem.Word.lift.carried(list))
      .toRight(NonEmptyVector.one(Problem.UnknownList(list)))

  private def kept(list: QueueImported.List): Either[Problems, QueueItem.List] =
    listed(list).flatMap(known =>
      if known == QueueItem.List.Acquire then Left(NonEmptyVector.one(Problem.AcquisitionList)) else Right(known)
    )

  def status(word: WireItem.Status): Either[Problems, Option[QueueItem.Status]] =
    QueueItem.Word.spoken(QueueItem.Word.lift.carried(word)) match
      case None         => Right(None)
      case Some(spoken) =>
        QueueItem.Status.read(spoken).map(Some(_)).toRight(NonEmptyVector.one(Problem.UnknownStatus(word)))

  private def actor(word: WireItem.Actor): Either[Problems, QueueItem.Actor] =
    QueueItem.Actor.read(QueueItem.Word.lift.carried(word)).toRight(NonEmptyVector.one(Problem.UnknownActor(word)))

  def patch(asked: WireItem.Patch): Either[Problems, QueueItem.Patch] =
    for
      stated <- asked.status.fold(Right(None))(status)
      acting <- asked.actor.fold(Right(None))(word => actor(word).map(Some(_)))
    yield QueueItem.Patch(
      status = stated,
      text = asked.text.map(QueueItem.Text.lift.carried(_)),
      topic = asked.topic.map(topic => QueueItem.Topic.stated(QueueItem.Topic.lift.carried(topic))),
      reason = asked.reason.map(reason => QueueItem.Reason.stated(QueueItem.Reason.lift.carried(reason))),
      goal = asked.goal.map(goal => Goal.Slug.stated(Goal.Slug.lift.carried(goal))),
      closedJob = asked.closedBy.map(job => QueueItem.Job.stated(QueueItem.Job.lift.carried(job))),
      actor = acting
    )

  private def goalsOf(items: Vector[QueueItem], related: GoalService.Worklist): Vector[WireItem.ItemGoals] =
    val titles = related.labels.map(label => label.slug -> label.title).toMap
    val byItem = related.links.groupBy(_.ref)
    items.flatMap { item =>
      val own = item.goal.toVector.map(slug =>
        WireItem.GoalRef(
          WireItem.Goal.lift.carried(slug),
          titles.get(slug).fold(WireItem.Title.lift.carried(slug))(WireItem.Title.lift.carried(_))
        )
      )
      val reference = QueueItem.Id.written(item.id)
      val linking = byItem
        .getOrElse(reference, Vector.empty)
        .map(found =>
          WireItem.GoalRef(WireItem.Goal.lift.carried(found.goal.slug), WireItem.Title.lift.carried(found.goal.title))
        )
      val refs = (own ++ linking).distinctBy(_.slug)
      Option.when(refs.nonEmpty)(WireItem.ItemGoals(WireItem.Id.lift.carried(item.id), refs)).toVector
    }

  def wire(item: QueueItem): WireItem =
    WireItem(
      id = WireItem.Id.lift.carried(item.id),
      list = QueueImported.List.lift.carried(item.list.wire),
      text = WireItem.Text.lift.carried(item.text),
      topic = item.topic.map(WireItem.Topic.lift.carried(_)),
      status = WireItem.Status.lift.carried(item.status.wire),
      reason = item.reason.map(WireItem.Reason.lift.carried(_)),
      createdAt = Some(WireItem.At.lift.carried(item.createdAt)),
      doneAt = item.doneAt.map(WireItem.At.lift.carried(_)),
      goal = item.goal.map(WireItem.Goal.lift.carried(_)),
      createdBy = item.createdJob.map(WireItem.Job.lift.carried(_)),
      closedBy = item.closedJob.map(WireItem.Job.lift.carried(_)),
      creator = Some(RequestedCreator.creation(item.mark.creator)),
      actor = item.actor.map(found => WireItem.Actor.lift.carried(found.wire))
    )
