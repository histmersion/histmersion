package com.histmersion
package server

import domain.media.imports.{MediaHttp, MediaRequests}
import util.http.Client
import util.runtime.Live

import munit.Assertions

import java.time.Duration

object MediaTrafficFixture:
  def settings: Live[MediaRequests] = Live.fixed(
    MediaRequests(
      MediaRequests.Interval(0L),
      Client.Seconds(30L),
      MediaRequests.Attempt(0),
      MediaRequests.Seconds(60L),
      MediaRequests.Redirects(5)
    )
  )
  def waiting: MediaHttp.Wait = new MediaHttp.Wait:
    def pause(period: Duration): Unit = Assertions.fail("the original import fixture unexpectedly retried")
