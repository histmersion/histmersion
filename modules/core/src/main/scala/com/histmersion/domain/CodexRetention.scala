package com.histmersion
package domain

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.AutomationAgents)
object CodexRetention:
  type EveryHours = EveryHours.T
  object EveryHours extends Newtype[Int, Pure]
  type FileName = FileName.T
  object FileName extends Newtype[String, Pure]
  type KeepDays = KeepDays.T
  object KeepDays extends Newtype[Int, Pure]
  type LastMs = LastMs.T
  object LastMs extends Newtype[Long, Pure]
  type NowMs = NowMs.T
  object NowMs extends Newtype[Long, Pure]

  type SessionDirs = SessionDirsValue
  type SessionDirsValue = SessionDirsValue.T
  object SessionDirsValue extends Newtype[String, Pure]

  val SessionDirs: List[SessionDirs] = List(SessionDirsValue("sessions"), SessionDirsValue("archived_sessions"))

  final case class FileInfo(rel: FileInfo.Rel, bytes: FileInfo.Bytes, modifiedMs: FileInfo.ModifiedMs)

  object FileInfo:
    type Rel = Rel.T
    object Rel extends Newtype[String, Pure]
    type Bytes = Bytes.T
    object Bytes extends Newtype[Long, Pure]
    type ModifiedMs = ModifiedMs.T
    object ModifiedMs extends Newtype[Long, Pure]

  private val DayMs = 24L * 60 * 60 * 1000

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def inSessions(rel: FileInfo.Rel): Boolean =
    val segs = rel.value.replace('\\', '/').split('/').toList.filter(_.nonEmpty)
    segs.size >= 2 && SessionDirs.exists(_.value == segs.head) && !segs.contains("..")

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def stale(files: List[FileInfo], nowMs: NowMs, keepDays: KeepDays): List[FileInfo] =
    if keepDays.value <= 0 then Nil
    else
      val cutoff = nowMs.value - keepDays.value.toLong * DayMs
      files.filter(f => inSessions(f.rel) && f.modifiedMs.value < cutoff).sortBy(f => f.modifiedMs.value: Long)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def sqliteFiles(names: List[FileName]): List[FileName] =
    names.filter(n => !n.value.contains('/') && n.value.endsWith(".sqlite")).sorted

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def due(lastMs: Option[LastMs], nowMs: NowMs, everyHours: EveryHours): Boolean =
    everyHours.value > 0 && lastMs.forall(l => nowMs.value - l.value >= everyHours.value.toLong * 60 * 60 * 1000)
