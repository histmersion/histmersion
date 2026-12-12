package com.histmersion.util.settings

import com.histmersion.util.storage.{Key, Root}
import java.time.Duration
import munit.FunSuite

final class CliSuite extends FunSuite:
  test("an empty token file names no file"):
    assertEquals(Cli.TokenFile("").located, None)
    assertEquals(Cli.TokenFile("   ").located, None)

  test("a token file is its directory and its name"):
    assertEquals(
      Cli.TokenFile("/home/someone/.config/histmersion/token").located,
      Some(Right(Cli.Located(directory = Root("/home/someone/.config/histmersion"), name = Key("token"))))
    )

  test("a file in the root directory and a bare name are located too"):
    assertEquals(Cli.TokenFile("/token").located, Some(Right(Cli.Located(directory = Root("/"), name = Key("token")))))
    assertEquals(Cli.TokenFile("token").located, Some(Right(Cli.Located(directory = Root("."), name = Key("token")))))

  test("after failed checks the wait doubles from the poll interval up to the backoff ceiling"):
    val counted = Iterator.iterate(Cli.Following.Failures.none.next)(_.next).take(7).toVector
    val waits = counted.map(_.waitAfter(Cli.Following.Poll(1000L), Cli.Following.Backoff(30L)).toSeconds)
    assertEquals(waits, Vector(1L, 2L, 4L, 8L, 16L, 30L, 30L))
    assertEquals(
      Cli.Following.Failures.none.waitAfter(poll = Cli.Following.Poll(1000L), backoff = Cli.Following.Backoff(30L)),
      Duration.ofSeconds(1L)
    )
    assertEquals(
      Cli.Following.Failures(3).waitAfter(poll = Cli.Following.Poll(90000L), backoff = Cli.Following.Backoff(30L)),
      Duration.ofSeconds(30L)
    )

  test("the failed checks a follow bears are reached by as many in a row"):
    val borne = Cli.Following.Failures.borne(Cli.Following.FailedPolls(5))
    assert(Ordering[Cli.Following.Failures].lt(Cli.Following.Failures(4), borne))
    assertEquals(Cli.Following.Failures(4).next, borne)
    assertEquals(Cli.Following.Timeout(60L).period, Duration.ofMinutes(1L))

  test("a path that ends in a parent or the directory itself names no file"):
    assert(Cli.TokenFile("/home/someone/..").located.exists(_.isLeft))
    assert(Cli.TokenFile("/home/someone/.").located.exists(_.isLeft))
