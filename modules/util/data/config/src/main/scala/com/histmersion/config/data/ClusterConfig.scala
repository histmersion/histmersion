package com.histmersion
package config.data

import kernel.boundary.config.NewtypeConfig.given
import util.data.cluster.{Cluster, Tuning}
import util.process.Run

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class ClusterConfig(pgPort: Cluster.Port, postgres: ClusterConfig.Postgres) derives ConfigReader:
  def settings: Either[ClusterConfig.Refusal, Cluster.Settings] =
    def sized(parameter: Tuning.Parameter, written: Tuning.Written): Either[ClusterConfig.Refusal, Tuning.Size] =
      Tuning.Size.from(written).toRight(ClusterConfig.Refusal.NotASize(parameter))
    for
      sharedBuffers <- sized(Tuning.Parameter.SharedBuffers, postgres.sharedBuffers)
      effectiveCacheSize <- sized(Tuning.Parameter.EffectiveCacheSize, postgres.effectiveCacheSize)
      workMem <- sized(Tuning.Parameter.WorkMem, postgres.workMem)
      maintenanceWorkMem <- sized(Tuning.Parameter.MaintenanceWorkMem, postgres.maintenanceWorkMem)
      time <- Run.Time
        .from(postgres.startSeconds.period.plus(postgres.stopSeconds.period))
        .left
        .map(_ => ClusterConfig.Refusal.NoTimeBound)
    yield Cluster.Settings(
      port = pgPort,
      start = postgres.startSeconds,
      stop = postgres.stopSeconds,
      tuning = Tuning(
        sharedBuffers = sharedBuffers,
        effectiveCacheSize = effectiveCacheSize,
        workMem = workMem,
        maintenanceWorkMem = maintenanceWorkMem,
        maxConnections = postgres.maxConnections
      ),
      tools = Run.Limits(time, ClusterConfig.output, ClusterConfig.grace),
      logTail = ClusterConfig.logTail
    )

object ClusterConfig:
  final case class Postgres(
      sharedBuffers: Tuning.Written,
      effectiveCacheSize: Tuning.Written,
      workMem: Tuning.Written,
      maintenanceWorkMem: Tuning.Written,
      maxConnections: Tuning.Connections,
      startSeconds: Cluster.Seconds,
      stopSeconds: Cluster.Seconds
  ) derives ConfigReader

  def output: Run.Output = Run.Output(65536)
  def grace: Run.Grace = Run.Grace(10000L)
  def logTail: Cluster.Tail = Cluster.Tail(window = Cluster.Bytes(16384L), lines = Cluster.Lines(40))

  enum Refusal derives CanEqual:
    case Unreadable(refused: ConfigDecodingError)
    case NotASize(parameter: Tuning.Parameter)
    case NoTimeBound

    def sentence: String = this match
      case Unreadable(refused) => refused.toString
      case NotASize(parameter) =>
        s"histmersion.runtime.postgres.${parameter.key} is not a size: \"auto\", \"\" or a number with TB, GB, MB or kB"
      case NoTimeBound => "histmersion.runtime.postgres.start-seconds and stop-seconds give no time bound"

  def settings(config: Config): Either[Refusal, Cluster.Settings] =
    ConfigReader[ClusterConfig]
      .from(config.getConfig("histmersion.runtime").root)
      .left
      .map(Refusal.Unreadable(_))
      .flatMap(_.settings)
