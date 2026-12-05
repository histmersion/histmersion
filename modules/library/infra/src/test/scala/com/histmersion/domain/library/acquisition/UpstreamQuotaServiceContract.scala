package com.histmersion.domain.library.acquisition

import com.histmersion.util.runtime.Scope
import hearth.kindlings.optics.syntax.*
import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

abstract class UpstreamQuotaServiceContract extends FunSuite:
  protected def withServices[A](clock: Clock)(use: (() => UpstreamQuotaService) => A): A

  final private class Moving(at: Instant) extends Clock:
    private val current = AtomicReference(at)
    def getZone: ZoneId = ZoneOffset.UTC
    override def withZone(zone: ZoneId): Clock = this
    def instant(): Instant = current.get()
    def advance(duration: Duration): Unit =
      val _ = current.updateAndGet(_.plus(duration))

  private def clock = Moving(Instant.parse("2026-12-05T23:59:00Z"))
  private def limits: CoreQuota.Limits = CoreQuota.Limits(
    perMinute = CoreQuota.Count(20L),
    dailyTokens = CoreQuota.Count(5L),
    searchDailyTokens = CoreQuota.Count(2L),
    lookupCost = CoreQuota.Count(1L),
    searchCost = CoreQuota.Count(1L),
    exhaustedPause = Duration.ofSeconds(60L),
    maxWait = Duration.ofSeconds(30L)
  )
  private def take(service: UpstreamQuotaService, purpose: CoreQuota.Purpose, cap: CoreQuota.Limits = limits) =
    service.reserve(cap, purpose).getOrElse(fail("the store refused a reservation"))
  private def state(service: UpstreamQuotaService) = service.state().getOrElse(fail("the store could not be read"))
  private def observe(service: UpstreamQuotaService, reply: CoreQuota.Reply): Unit =
    val _ = service.observe(limits, reply).getOrElse(fail("the observation was not stored"))

  test("search leaves tokens for lookups and downloads; every reservation is spent, including a failed call"):
    withServices(clock) { create =>
      val service = create()
      assertEquals(take(service, CoreQuota.Purpose.Search), Right(Duration.ZERO))
      assertEquals(take(service, CoreQuota.Purpose.Search), Right(Duration.ZERO))
      assert(take(service, CoreQuota.Purpose.Search).isLeft)
      assertEquals(take(service, CoreQuota.Purpose.Lookup), Right(Duration.ZERO))
      observe(service, CoreQuota.Reply.Failed)
      assertEquals(take(service, CoreQuota.Purpose.Download), Right(Duration.ZERO))
      assertEquals(take(service, CoreQuota.Purpose.Lookup), Right(Duration.ZERO))
      assert(take(service, CoreQuota.Purpose.Lookup).isLeft)
      assertEquals(state(service).lookupTokens, CoreQuota.Count(3L))
      assertEquals(state(service).searchTokens, CoreQuota.Count(2L))
    }

  test("a restart keeps both token counters, the rate window and the longest upstream block"):
    val time = clock
    withServices(time) { create =>
      val before = create()
      assert(take(before, CoreQuota.Purpose.Search).isRight)
      assert(take(before, CoreQuota.Purpose.Lookup).isRight)
      observe(
        before,
        CoreQuota.Reply.Answered(
          Map(
            CoreQuota.HeaderName("x-ratelimit-limit") -> CoreQuota.HeaderValue("10"),
            CoreQuota.HeaderName("x-ratelimit-remaining") -> CoreQuota.HeaderValue("0"),
            CoreQuota.HeaderName("x-ratelimit-retry-after") -> CoreQuota.HeaderValue("2026-12-06T00:02:00+0000")
          )
        )
      )
      observe(before, CoreQuota.Reply.Throttled(Some(CoreQuota.HeaderValue("5"))))
      val after = create()
      assertEquals(state(after).lookupTokens, CoreQuota.Count(1L))
      assertEquals(state(after).searchTokens, CoreQuota.Count(1L))
      assertEquals(state(after).window.flatMap(_.limit), Some(CoreQuota.Count(10L)))
      time.advance(Duration.ofSeconds(61L))
      assert(take(after, CoreQuota.Purpose.Lookup).isLeft)
      time.advance(Duration.ofMinutes(2L))
      assertEquals(take(after, CoreQuota.Purpose.Search), Right(Duration.ZERO))
      assertEquals(state(after).lookupTokens, CoreQuota.Count(0L))
      assertEquals(state(after).searchTokens, CoreQuota.Count(1L))
    }

  test("the minute pace uses the smaller upstream limit, reserves future slots and refuses a wait over the setting"):
    val time = clock
    withServices(time) { create =>
      val service = create()
      observe(
        service,
        CoreQuota.Reply.Answered(Map(CoreQuota.HeaderName("x-ratelimit-limit") -> CoreQuota.HeaderValue("1")))
      )
      assertEquals(take(service, CoreQuota.Purpose.Lookup), Right(Duration.ZERO))
      assertEquals(take(service, CoreQuota.Purpose.Lookup), Left(CoreQuota.Refusal.Paced(Duration.ofMinutes(1L))))
      assertEquals(state(service).lookupTokens, CoreQuota.Count(1L))
      val waiting = limits.modify(_.maxWait).setTo(Duration.ofMinutes(1L))
      assertEquals(take(service, CoreQuota.Purpose.Lookup, waiting), Right(Duration.ofMinutes(1L)))
      assert(take(service, CoreQuota.Purpose.Lookup, waiting).isLeft)
      time.advance(Duration.ofMinutes(1L))
      assert(take(service, CoreQuota.Purpose.Lookup).isLeft)
    }

  test("download cost is corrected from adjacent rate windows, never after an intervening reservation"):
    withServices(clock) { create =>
      val service = create()
      def window(remaining: CoreQuota.HeaderValue) = CoreQuota.Reply.Answered(
        Map(
          CoreQuota.HeaderName("x-ratelimit-limit") -> CoreQuota.HeaderValue("10"),
          CoreQuota.HeaderName("x-ratelimit-remaining") -> remaining
        )
      )
      observe(service, window(CoreQuota.HeaderValue("10")))
      assert(take(service, CoreQuota.Purpose.Download).isRight)
      observe(service, window(CoreQuota.HeaderValue("7")))
      assertEquals(state(service).lookupTokens, CoreQuota.Count(3L))
      assert(take(service, CoreQuota.Purpose.Download).isRight)
      assert(take(service, CoreQuota.Purpose.Lookup).isRight)
      observe(service, window(CoreQuota.HeaderValue("1")))
      assertEquals(state(service).lookupTokens, CoreQuota.Count(5L))
    }

  test("numeric, HTTP date, ISO and CORE retry times survive restart; missing and invalid times use the pause"):
    Vector(
      Some(CoreQuota.HeaderValue("120")),
      Some(CoreQuota.HeaderValue("Sun, 06 Dec 2026 00:01:00 GMT")),
      Some(CoreQuota.HeaderValue("2026-12-06T00:01:00Z")),
      Some(CoreQuota.HeaderValue("2026-12-06T00:01:00+0000")),
      Some(CoreQuota.HeaderValue("invalid")),
      None
    ).foreach { retry =>
      val time = clock
      withServices(time) { create =>
        observe(create(), CoreQuota.Reply.Throttled(retry))
        val restarted = create()
        assert(take(restarted, CoreQuota.Purpose.Lookup).isLeft)
        time.advance(Duration.ofMinutes(3L))
        assert(take(restarted, CoreQuota.Purpose.Lookup).isRight)
      }
    }

  test("parallel callers cannot spend the same token"):
    withServices(clock) { create =>
      val service = create()
      val cap = limits
      val results = Scope.supervised {
        val running = Vector.fill(12)(Scope.fork(service.reserve(cap, CoreQuota.Purpose.Lookup)))
        running.map(_.join())
      }
      assertEquals(results.count(_.exists(_.isRight)), 5)
      assertEquals(state(service).lookupTokens, CoreQuota.Count(5L))
    }
