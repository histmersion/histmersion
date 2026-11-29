package com.histmersion
package domain.media.covers

import com.histmersion.util.database.Transactor
import com.histmersion.domain.library.Citekey
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.TwoCases

@tolerated(LintRule.Direction, "pending G12 (a domain names only lower places)")
trait CoverService:
  def illustrationCandidates(
      only: Option[Citekey],
      refresh: CoverService.CandidatesRefresh,
      limit: CoverService.CandidatesLimit
  ): List[Citekey]
  def coverCandidates(
      only: Option[Citekey],
      refresh: CoverService.CandidatesRefresh,
      limit: CoverService.CandidatesLimit
  ): List[CoverKeys]

object CoverService:
  type CandidatesLimit = CandidatesLimit.T
  object CandidatesLimit extends Newtype[Int, Pure]
  enum CandidatesRefresh derives CanEqual:
    case Refresh, Reuse
  object CandidatesRefresh extends TwoCases[CandidatesRefresh]:
    extension (candidatesRefresh: CandidatesRefresh) def candidatesRefresh: Boolean = candidatesRefresh == Refresh

  def apply(db: Transactor): CoverService = Implementation(db)

  final private class Implementation(db: Transactor) extends CoverService:
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def illustrationCandidates(
        only: Option[Citekey],
        refresh: CandidatesRefresh,
        limit: CandidatesLimit
    ): List[Citekey] =
      db.read(
        CoverRepo.illustrationCandidates(
          only.map(c => CoverRepo.Only(c.value)),
          (if refresh.candidatesRefresh then CoverRepo.Refresh.Refresh else CoverRepo.Refresh.Reuse),
          CoverRepo.Limit(limit.value)
        )
      ).map(Citekey.assume(_))
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def coverCandidates(only: Option[Citekey], refresh: CandidatesRefresh, limit: CandidatesLimit): List[CoverKeys] =
      db.read(
        CoverRepo.coverCandidates(
          only.map(c => CoverRepo.Only(c.value)),
          (if refresh.candidatesRefresh then CoverRepo.Refresh.Refresh else CoverRepo.Refresh.Reuse),
          CoverRepo.Limit(limit.value)
        )
      )

  final class InMemory extends CoverService:
    def illustrationCandidates(
        only: Option[Citekey],
        refresh: CandidatesRefresh,
        limit: CandidatesLimit
    ): List[Citekey] = Nil
    def coverCandidates(only: Option[Citekey], refresh: CandidatesRefresh, limit: CandidatesLimit): List[CoverKeys] =
      Nil
