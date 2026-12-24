package com.histmersion
package config.settings

import kernel.boundary.config.NewtypeConfig.given
import util.log.{Query, Recording, Retention}
import util.storage.Root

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
    counted: Recording.Counted,
    listLimit: Query.Limit,
    maxListLimit: Query.Limit
) derives ConfigReader:
  def limits: Query.Limits = Query.Limits(standard = listLimit, most = maxListLimit)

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
