package com.histmersion.config.http

import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.util.http.Client
import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class HttpConfig(
    userAgent: Client.Agent,
    connectTimeoutSeconds: Client.Seconds,
    readTimeoutSeconds: Client.Seconds,
    streamChunkBytes: Client.ChunkBytes,
    streamHeadBytes: Client.HeadBytes
) derives ConfigReader:
  def client: Client =
    Client(
      agent = userAgent,
      connectTimeout = connectTimeoutSeconds,
      readTimeout = readTimeoutSeconds,
      streaming = Client.Streaming(streamChunkBytes, streamHeadBytes)
    )

object HttpConfig:
  final case class Root(histmersion: Block) derives ConfigReader

  final case class Block(http: HttpConfig) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, Client] =
    ConfigReader[Root].from(root.root).map(_.histmersion.http.client)
