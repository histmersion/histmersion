package com.histmersion
package config

import com.histmersion.util.problem.{Problem, Problems}
import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.numeric.Interval

import PgTuning.Connections
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.UtilDatabase)
final case class PgTuning(
    sharedBuffers: PgSize,
    effectiveCacheSize: PgSize,
    workMem: PgSize,
    maintenanceWorkMem: PgSize,
    maxConnections: Connections
):

  def size(parameter: PgParameter): PgSize = parameter match
    case PgParameter.SharedBuffers      => sharedBuffers
    case PgParameter.EffectiveCacheSize => effectiveCacheSize
    case PgParameter.WorkMem            => workMem
    case PgParameter.MaintenanceWorkMem => maintenanceWorkMem

  def sizes(ram: Option[ByteCount]): List[(PgParameter, PgBytes)] =
    PgParameter.values.toList.flatMap(p => size(p).on(p, ram).map(p -> _))

  def automatic(ram: Option[ByteCount]): List[(PgParameter, PgBytes)] =
    PgParameter.values.toList.filter(p => size(p) == PgSize.Auto).flatMap(p => ram.map(r => p -> p.auto(r)))

  def admits(pool: DbPoolConfig): Either[Problem, Unit] =
    val room = maxConnections.room
    Either.cond(
      pool.max.peak <= room,
      (),
      Problem.Config.Setting(
        Problem.SettingKey("histmersion.db.pool.max"),
        Problem.Config.Fault.PoolOverConnections(
          Problem.Count.of(pool.max),
          Problem.SettingKey("histmersion.runtime.postgres.max-connections"),
          Problem.Count.of(maxConnections),
          DbPoolConfig.Max.most(room).fold(Problem.Count(0L))(Problem.Count.of(_)),
          Problem.Count.of(Connections.Reserved)
        )
      )
    )

@tolerated(LintRule.Derives, "pending G18 (derives instead of hand-written givens)")
object PgTuning:

  type Connections = Connections.T
  object Connections extends Newtype[Int, Interval.Closed[1, 262143]]:
    val Reserved: Connections = Connections(5)

    extension (c: Connections) def room: Int = c.value - Reserved.value

  final case class Written(
      sharedBuffers: PgSize.Written,
      effectiveCacheSize: PgSize.Written,
      workMem: PgSize.Written,
      maintenanceWorkMem: PgSize.Written,
      maxConnections: Connections
  ) derives ConfigReader:

    def tuning: Either[Problems, PgTuning] =
      def read(p: PgParameter, w: PgSize.Written): Either[Problems, PgSize] =
        w.size.toRight(
          Problem.Config.Setting(Problem.SettingKey.of(p.key), Problem.Config.Fault.NotSize(Problem.Raw.of(w)))
        )
      (
        read(PgParameter.SharedBuffers, sharedBuffers),
        read(PgParameter.EffectiveCacheSize, effectiveCacheSize),
        read(PgParameter.WorkMem, workMem),
        read(PgParameter.MaintenanceWorkMem, maintenanceWorkMem)
      ).allOrProblems.map((s, e, w, m) => PgTuning(s, e, w, m, maxConnections))

  given ConfigReader[PgTuning] = ConfigLayers.checking(summon[ConfigReader[Written]])(_.tuning)
