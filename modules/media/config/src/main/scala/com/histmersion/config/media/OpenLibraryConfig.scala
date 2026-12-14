package com.histmersion
package config.media

import domain.media.assets.Bytes
import domain.media.covers.OpenLibrary
import domain.media.imports.MediaRequests
import kernel.boundary.config.NewtypeConfig.given
import util.http.Client

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.scalaland.chimney.dsl.*
import org.ekrich.config.Config

final case class OpenLibraryConfig(
    maxBytes: Bytes.Limit,
    timeoutSeconds: Client.Seconds,
    maxRetries: MediaRequests.Attempt,
    maxRetryAfterSeconds: MediaRequests.Seconds,
    maxRedirects: MediaRequests.Redirects,
    covers: OpenLibraryConfig.Covers
) derives ConfigReader:
  def requests: MediaRequests =
    this
      .into[MediaRequests]
      .withFieldComputed(_.interval, _.covers.requestIntervalMs)
      .withFieldRenamed(_.timeoutSeconds, _.timeout)
      .withFieldRenamed(_.maxRetries, _.retries)
      .withFieldRenamed(_.maxRetryAfterSeconds, _.maxRetryAfter)
      .withFieldRenamed(_.maxRedirects, _.redirects)
      .withFieldUnused(_.maxBytes)
      .withFieldUnused(_.covers)
      .transform

  def remote: OpenLibrary.Settings =
    covers
      .into[OpenLibrary.Settings]
      .withFieldRenamed(_.openLibraryUrl, _.images)
      .withFieldRenamed(_.openLibraryPage, _.pages)
      .withFieldUnused(_.requestIntervalMs)
      .transform

object OpenLibraryConfig:
  final case class Covers(
      openLibraryUrl: OpenLibrary.BaseUrl,
      openLibraryPage: OpenLibrary.BaseUrl,
      requestIntervalMs: MediaRequests.Interval,
      size: OpenLibrary.Size,
      thumbSize: OpenLibrary.Size
  ) derives ConfigReader
  final case class Block(media: OpenLibraryConfig) derives ConfigReader
  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, OpenLibraryConfig] =
    ConfigReader[Root].from(root.root).map(_.histmersion.media)
