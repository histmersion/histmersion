package com.histmersion.util.identity

import com.histmersion.domain.kernel.database.Transactor
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.Problems
import java.util.concurrent.atomic.AtomicReference

trait RecordService:
  def fates(uids: Set[Id[Record]]): Either[Problems, Record.Fates]

object RecordService:
  def apply(transactor: Transactor, repository: Record.Repository): RecordService =
    Implementation(transactor = transactor, repository = repository)

  final private class Implementation(transactor: Transactor, repository: Record.Repository) extends RecordService:
    def fates(uids: Set[Id[Record]]): Either[Problems, Record.Fates] =
      if uids.isEmpty then Right(Record.Fates.none) else transactor.read(repository.fates(uids))

  final class InMemory(state: AtomicReference[Record.Fates]) extends RecordService:
    def redirect(from: Id[Record], to: Id[Record]): Unit =
      val _ = state.updateAndGet(kept => Record.Fates(kept.redirects.updated(from, to), kept.tombstones))

    def remove(uid: Id[Record], at: Referable.Removed): Unit =
      val _ = state.updateAndGet(kept => Record.Fates(kept.redirects, kept.tombstones.updated(uid, at)))

    def fates(uids: Set[Id[Record]]): Either[Problems, Record.Fates] =
      val kept = state.get()
      val redirects = uids.toVector
        .map(uid => uid -> Referable.Records.followed(kept.redirects, uid))
        .filter((uid, last) => uid != last)
        .toMap
      val asked = uids ++ redirects.values
      Right(Record.Fates(redirects = redirects, tombstones = kept.tombstones.filter((uid, _) => asked.contains(uid))))
