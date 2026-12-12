package com.histmersion.config.settings

import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.util.log.{Recording, Retention}
import com.histmersion.util.storage.Root
import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class LogConfig(
    dir: Root,
    keepDays: Retention.Days,
    keepProblemDays: Retention.Days,
    maxBytes: Retention.Bytes,
    queueSize: Recording.Queue,
    batchSize: Recording.Batch,
    flushMillis: Recording.Flush,
    backlog: Recording.Backlog,
    pruneEveryMinutes: Retention.Minutes,
    counted: Recording.Counted
) derives ConfigReader:
  def recording(fallback: Root): Recording =
    Recording(
      dir = dir.orElse(fallback),
      retention = Retention(ordinary = keepDays, problems = keepProblemDays, largest = maxBytes),
      queue = queueSize,
      batch = batchSize,
      flush = flushMillis,
      backlog = backlog,
      pruneEvery = pruneEveryMinutes,
      counted = counted
    )

object LogConfig:
  final case class Block(log: LogConfig) derives ConfigReader

  final case class Document(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, LogConfig] =
    ConfigReader[Document].from(root.root).map(_.histmersion.log)
