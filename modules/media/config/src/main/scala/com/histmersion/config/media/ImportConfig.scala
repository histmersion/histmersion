package com.histmersion
package config.media

import domain.media.assets.Bytes
import domain.media.imports.{ImportTarget, MediaJobs, MediaRequests}
import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given
import util.http.Client

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*
import org.ekrich.config.Config

final case class ImportConfig(
    requestIntervalMs: MediaRequests.Interval,
    timeoutSeconds: Client.Seconds,
    maxRetries: MediaRequests.Attempt,
    maxRetryAfterSeconds: MediaRequests.Seconds,
    maxRedirects: MediaRequests.Redirects,
    defaultLimit: ImportTarget.Limit,
    maxLimit: ImportTarget.Limit,
    importBatch: MediaJobs.Batch,
    samples: ImportConfig.Samples,
    maxBytes: Bytes.Limit
) derives ConfigReader:
  def requests: MediaRequests =
    this
      .into[MediaRequests]
      .withFieldRenamed(_.requestIntervalMs, _.interval)
      .withFieldRenamed(_.timeoutSeconds, _.timeout)
      .withFieldRenamed(_.maxRetries, _.retries)
      .withFieldRenamed(_.maxRetryAfterSeconds, _.maxRetryAfter)
      .withFieldRenamed(_.maxRedirects, _.redirects)
      .withFieldUnused(_.defaultLimit)
      .withFieldUnused(_.maxLimit)
      .withFieldUnused(_.importBatch)
      .withFieldUnused(_.samples)
      .withFieldUnused(_.maxBytes)
      .transform

object ImportConfig:
  type Samples = Samples.T
  object Samples extends Newtype[Int, Pure]
  final case class Block(media: ImportConfig) derives ConfigReader
  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, ImportConfig] =
    ConfigReader[Root].from(root.root).map(_.histmersion.media)
