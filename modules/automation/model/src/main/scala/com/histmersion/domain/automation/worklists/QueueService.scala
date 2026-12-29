package com.histmersion
package domain.automation.worklists

import domain.automation.goals.GoalService
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.data.exchange.{Bundle, Carried}
import util.database.SharedState
import util.identity.Record
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

trait QueueService:
  def labels(uids: Set[Id[Record]]): Either[Problems, Map[Id[Record], QueueItem.Text]]
  def snapshot: Either[Problems, Vector[QueueItem]]
  def add(value: QueueItem.Add)(using Creator): Either[Problems, QueueItem]
  def put(value: QueueItem, expected: Option[Bundle.Time])(using Creator): Either[Problems, Unit]
  def remove(uid: Id[Record], expected: Bundle.Time)(using Creator): Either[Problems, Unit]
  def listed(list: QueueItem.List): Either[Problems, Vector[QueueItem]]
  def tally(list: QueueItem.List): Either[Problems, QueueItem.Tally]
  def scoped(list: QueueItem.List, scope: QueueItem.Scope): Either[Problems, Vector[QueueItem]]
  def paged(list: QueueItem.List, page: QueueItem.Page): Either[Problems, QueueItem.Paged]
  final def logged(page: QueueItem.Page): Either[Problems, QueueItem.Paged] = paged(QueueItem.List.Log, page)
  def addition(value: QueueItem.Addition)(using Creator): Either[Problems, QueueItem]
  def patched(id: QueueItem.Id, patch: QueueItem.Patch)(using Creator): Either[Problems, QueueItem]
  def removed(id: QueueItem.Id)(using Creator): Either[Problems, QueueItem]
  def replace(file: QueueFile, mode: QueueFile.Mode)(using
      Granted.ResearchWrite,
      Creator
  ): Either[Problems, QueueFile.Imported]

object QueueService:
  trait Repository:
    def listed(list: QueueItem.List)(using ReadTx): Either[Problems, Vector[QueueItem]]
    def tally(list: QueueItem.List)(using ReadTx): Either[Problems, QueueItem.Tally]
    def cleared(list: QueueItem.List)(using WriteTx): Either[Problems, Vector[QueueItem.Id]]
    def labels(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Map[Id[Record], QueueItem.Text]]
    def snapshot(using ReadTx): Either[Problems, Vector[QueueItem]]
    def insert(value: QueueItem)(using WriteTx): Either[Problems, QueueItem]
    def put(value: QueueItem, expected: Option[Bundle.Time])(using WriteTx): Either[Problems, Unit]
    def remove(uid: Id[Record], expected: Bundle.Time)(using WriteTx): Either[Problems, Unit]
    def mentioning(needles: Vector[QueueItem.Needle])(using ReadTx): Either[Problems, Vector[QueueItem]]
    def scoped(list: QueueItem.List, scope: QueueItem.Scope)(using ReadTx): Either[Problems, Vector[QueueItem]]
    def paged(list: QueueItem.List, page: QueueItem.Page)(using ReadTx): Either[Problems, QueueItem.Paged]
    def located(id: QueueItem.Id)(using WriteTx): Either[Problems, Option[QueueItem]]
    def changed(value: QueueItem)(using WriteTx): Either[Problems, Unit]
    def deleted(id: QueueItem.Id)(using WriteTx): Either[Problems, Unit]

  trait Worklog:
    def mentioning(needles: Vector[QueueItem.Needle])(using ReadTx): Either[Problems, Vector[QueueItem]]
    def logged(text: QueueItem.Text, topic: QueueItem.Topic, creator: Creator)(using
        WriteTx
    ): Either[Problems, QueueItem]

  object Worklog:
    def apply(repository: Repository, site: Carried.Site): Worklog = Stored(repository, site)

    final private class Stored(repository: Repository, site: Carried.Site) extends Worklog:
      def mentioning(needles: Vector[QueueItem.Needle])(using ReadTx): Either[Problems, Vector[QueueItem]] =
        repository.mentioning(needles)
      def logged(text: QueueItem.Text, topic: QueueItem.Topic, creator: Creator)(using
          WriteTx
      ): Either[Problems, QueueItem] =
        repository.insert(fresh(QueueItem.Add(QueueItem.List.Log, text, Some(topic), None), site)(using creator))

    def mentioned(items: Vector[QueueItem], needles: Vector[QueueItem.Needle]): Vector[QueueItem] =
      items
        .filter(item => item.status != QueueItem.Status.Note && needles.exists(QueueItem.Needle.in(item)))
        .sortBy(_.id)

  private def missing(id: QueueItem.Id): Problems = NonEmptyVector.one(QueueItem.Refused.Missing(id))

  def apply(transactor: Transactor, repository: Repository, site: Carried.Site): QueueService =
    Implementation(transactor, repository, site)

  private def fresh(value: QueueItem.Add, site: Carried.Site)(using creator: Creator): QueueItem =
    val mark = site.fresh(creator)
    QueueItem(
      QueueItem.Id(0),
      mark,
      value.list,
      value.text,
      value.topic,
      QueueItem.Status.Open,
      value.reason,
      mark.updated,
      None,
      Some(if value.topic.contains(QueueItem.Topic("agent review")) then QueueItem.Actor.Agents
      else QueueItem.Actor.Person),
      None,
      createdJob = None,
      closedJob = None
    )

  private def entered(list: QueueItem.List, entry: QueueFile.Entry, site: Carried.Site)(using Creator): QueueItem =
    val row = fresh(QueueItem.Add(list, entry.text, entry.topic, None), site)
    row
      .modify(_.status)
      .setTo(entry.status)
      .modify(_.createdAt)
      .setTo(entry.createdAt.getOrElse(row.mark.updated))
      .modify(_.doneAt)
      .setTo(Option.when(entry.status == QueueItem.Status.Done)(row.mark.updated))

  final private class Implementation(transactor: Transactor, repository: Repository, site: Carried.Site)
      extends QueueService:
    def labels(uids: Set[Id[Record]]): Either[Problems, Map[Id[Record], QueueItem.Text]] =
      transactor.read(repository.labels(uids))
    def snapshot: Either[Problems, Vector[QueueItem]] = transactor.read(repository.snapshot)
    def add(value: QueueItem.Add)(using Creator): Either[Problems, QueueItem] =
      transactor.write(repository.insert(fresh(value, site)))
    def put(value: QueueItem, expected: Option[Bundle.Time])(using Creator): Either[Problems, Unit] =
      transactor.write(repository.put(value, expected))
    def remove(uid: Id[Record], expected: Bundle.Time)(using Creator): Either[Problems, Unit] =
      transactor.write(repository.remove(uid, expected))
    def listed(list: QueueItem.List): Either[Problems, Vector[QueueItem]] = transactor.read(repository.listed(list))
    def tally(list: QueueItem.List): Either[Problems, QueueItem.Tally] = transactor.read(repository.tally(list))
    def scoped(list: QueueItem.List, scope: QueueItem.Scope): Either[Problems, Vector[QueueItem]] =
      transactor.read(repository.scoped(list, scope))
    def paged(list: QueueItem.List, page: QueueItem.Page): Either[Problems, QueueItem.Paged] =
      transactor.read(repository.paged(list, page))
    def addition(value: QueueItem.Addition)(using creator: Creator): Either[Problems, QueueItem] =
      val mark = site.fresh(QueueItem.queuedBy(creator))
      QueueItem
        .added(QueueItem.Id(0), mark, value, site.clock)
        .flatMap(row => transactor.write(repository.insert(row)))
    def patched(id: QueueItem.Id, patch: QueueItem.Patch)(using Creator): Either[Problems, QueueItem] =
      transactor.write {
        for
          held <- repository.located(id).flatMap(_.toRight(missing(id)))
          next <- QueueItem.patched(held, patch, Bundle.Time.now(site.clock))
          _ <- repository.changed(next)
        yield next
      }
    def removed(id: QueueItem.Id)(using Creator): Either[Problems, QueueItem] =
      transactor.write {
        for
          held <- repository.located(id).flatMap(_.toRight(missing(id)))
          _ <- repository.deleted(id)
        yield held
      }
    def replace(file: QueueFile, mode: QueueFile.Mode)(using
        Granted.ResearchWrite,
        Creator
    ): Either[Problems, QueueFile.Imported] =
      transactor.write {
        for
          removed <- mode match
            case QueueFile.Mode.Replace => repository.cleared(file.list)
            case QueueFile.Mode.Merge   => Right(Vector.empty)
          _ <- file.entries.foldLeft[Either[Problems, Unit]](Right(())) { (before, entry) =>
            before.flatMap(_ => repository.insert(entered(file.list, entry, site)).map(_ => ()))
          }
        yield file.imported(removed)
      }

  final class InMemory(state: SharedState[Vector[QueueItem]], site: Carried.Site) extends QueueService:
    def remove(uid: Id[Record], expected: Bundle.Time)(using Creator): Either[Problems, Unit] = state.atomically {
      val kept = state.get()
      if !kept.exists(value => value.mark.uid == uid && value.mark.updated == expected) then
        Left(NonEmptyVector.one(GoalService.Refused.Concurrent))
      else
        state.set(kept.filterNot(_.mark.uid == uid))
        Right(())
    }
    def labels(uids: Set[Id[Record]]): Either[Problems, Map[Id[Record], QueueItem.Text]] =
      Right(state.get().filter(value => uids(value.mark.uid)).map(value => value.mark.uid -> value.text).toMap)
    private val sequence = SharedState(QueueItem.Id.next(state.get()))

    def kept: GoalService.References.Kept =
      val before = state.get()
      () => state.set(before)

    def worklog: Worklog = new Worklog:
      def mentioning(needles: Vector[QueueItem.Needle])(using ReadTx): Either[Problems, Vector[QueueItem]] =
        Right(Worklog.mentioned(state.get(), needles))
      def logged(text: QueueItem.Text, topic: QueueItem.Topic, creator: Creator)(using
          WriteTx
      ): Either[Problems, QueueItem] =
        state.joined {
          val row = fresh(QueueItem.Add(QueueItem.List.Log, text, Some(topic), None), site)(using creator)
            .modify(_.id)
            .setTo(sequence.getAndUpdate(QueueItem.Id.advance))
          val _ = state.updateAndGet(_ :+ row)
          Right(row)
        }

    def snapshot: Either[Problems, Vector[QueueItem]] = Right(
      state.get().sortWith((a, b) => a.mark.uid.precedes(b.mark.uid))
    )
    def listed(list: QueueItem.List): Either[Problems, Vector[QueueItem]] =
      Right(state.get().filter(_.list == list).sortBy(_.id))
    def tally(list: QueueItem.List): Either[Problems, QueueItem.Tally] =
      Right(QueueItem.Tally.of(state.get().filter(_.list == list)))
    def scoped(list: QueueItem.List, scope: QueueItem.Scope): Either[Problems, Vector[QueueItem]] =
      Right(state.get().filter(item => item.list == list && QueueItem.Scope.holds(scope)(item)).sortBy(_.id))
    def paged(list: QueueItem.List, page: QueueItem.Page): Either[Problems, QueueItem.Paged] =
      Right(QueueItem.Paged.listed(state.get(), list, page))
    def addition(value: QueueItem.Addition)(using creator: Creator): Either[Problems, QueueItem] = state.atomically {
      val mark = site.fresh(QueueItem.queuedBy(creator))
      QueueItem.added(sequence.get(), mark, value, site.clock).map { row =>
        val _ = sequence.getAndUpdate(QueueItem.Id.advance)
        val _ = state.updateAndGet(_ :+ row)
        row
      }
    }
    def patched(id: QueueItem.Id, patch: QueueItem.Patch)(using Creator): Either[Problems, QueueItem] =
      state.atomically {
        for
          held <- state.get().find(_.id == id).toRight(missing(id))
          next <- QueueItem.patched(held, patch, Bundle.Time.now(site.clock))
        yield
          val _ = state.updateAndGet(_.map(row => if row.id == id then next else row))
          next
      }
    def removed(id: QueueItem.Id)(using Creator): Either[Problems, QueueItem] = state.atomically {
      state
        .get()
        .find(_.id == id)
        .toRight(missing(id))
        .map { held =>
          val _ = state.updateAndGet(_.filterNot(_.id == id))
          held
        }
    }
    def replace(file: QueueFile, mode: QueueFile.Mode)(using
        Granted.ResearchWrite,
        Creator
    ): Either[Problems, QueueFile.Imported] =
      state.atomically {
        val before = state.get()
        val removed = mode match
          case QueueFile.Mode.Replace => before.filter(_.list == file.list).sortBy(_.id).map(_.id)
          case QueueFile.Mode.Merge   => Vector.empty
        val kept = mode match
          case QueueFile.Mode.Replace => before.filterNot(_.list == file.list)
          case QueueFile.Mode.Merge   => before
        val added = file.entries.map(entry =>
          entered(file.list, entry, site).modify(_.id).setTo(sequence.getAndUpdate(QueueItem.Id.advance))
        )
        state.set(kept ++ added)
        Right(file.imported(removed))
      }
    def add(value: QueueItem.Add)(using Creator): Either[Problems, QueueItem] = state.atomically {
      val row = fresh(value, site).modify(_.id).setTo(sequence.getAndUpdate(QueueItem.Id.advance))
      if state.get().exists(_.mark.uid == row.mark.uid) then Left(NonEmptyVector.one(GoalService.Refused.Concurrent))
      else
        val _ = state.updateAndGet(_ :+ row)
        Right(row)
    }
    def put(value: QueueItem, expected: Option[Bundle.Time])(using Creator): Either[Problems, Unit] = state.atomically {
      val before = state.get()
      val held = before.find(_.mark.uid == value.mark.uid)
      val inserted = Option.when(expected.isEmpty)(sequence.getAndUpdate(QueueItem.Id.advance))
      if held.map(_.mark.updated) != expected then Left(NonEmptyVector.one(GoalService.Refused.Concurrent))
      else
        val kept = held.fold(value.modify(_.id).setTo(inserted.getOrElse(value.id)))(old =>
          value
            .modify(_.id)
            .setTo(old.id)
            .modify(_.mark.creator)
            .setTo(old.mark.creator)
            .modify(_.goal)
            .setTo(old.goal)
            .modify(_.createdJob)
            .setTo(old.createdJob)
            .modify(_.closedJob)
            .setTo(old.closedJob)
            .modify(_.actor)
            .setTo(old.actor)
        )
        state.set(before.filterNot(_.mark.uid == kept.mark.uid) :+ kept)
        Right(())
    }
