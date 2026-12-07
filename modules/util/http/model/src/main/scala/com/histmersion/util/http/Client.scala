package com.histmersion.util.http

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Positive

final case class Client(
    agent: Client.Agent,
    connectTimeout: Client.Seconds,
    readTimeout: Client.Seconds,
    streaming: Client.Streaming
) derives CanEqual

object Client:
  enum Protocol derives CanEqual:
    case Automatic, Http1
  final case class Streaming(chunkBytes: ChunkBytes, headBytes: HeadBytes) derives CanEqual

  type ChunkBytes = ChunkBytes.T
  object ChunkBytes extends Newtype[Long, Positive]:
    extension (size: ChunkBytes) private[http] def count: Long = unwrap(size)

  type HeadBytes = HeadBytes.T
  object HeadBytes extends Newtype[Long, Positive]:
    extension (size: HeadBytes) private[http] def count: Long = unwrap(size)

  type Agent = Agent.T
  object Agent extends Newtype[String, Pure]:
    extension (agent: Agent) private[http] def text: String = unwrap(agent)

  type Seconds = Seconds.T
  object Seconds extends Newtype[Long, Positive]:
    extension (seconds: Seconds) private[http] def count: Long = unwrap(seconds)
