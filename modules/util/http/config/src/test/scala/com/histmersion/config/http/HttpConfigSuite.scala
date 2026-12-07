package com.histmersion.config.http

import com.histmersion.util.http.Client
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class HttpConfigSuite extends FunSuite:
  test("the http block is the outbound client; a timeout that is not positive is refused"):
    def read(connect: Int) = HttpConfig.settings(
      ConfigFactory.parseString(
        s"""histmersion.http { user-agent = "zq-agent", connect-timeout-seconds = $connect, read-timeout-seconds = 60, stream-chunk-bytes = 65536, stream-head-bytes = 65536 }"""
      )
    )
    assertEquals(
      read(10),
      Right(
        Client(
          Client.Agent("zq-agent"),
          Client.Seconds(10L),
          Client.Seconds(60L),
          Client.Streaming(Client.ChunkBytes(65536), Client.HeadBytes(65536L))
        )
      )
    )
    assert(read(0).isLeft)
