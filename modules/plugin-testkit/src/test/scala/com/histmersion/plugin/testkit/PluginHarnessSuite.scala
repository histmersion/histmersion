package com.histmersion
package plugin.testkit

import plugin.api.{Http, Plugin, Registry, SecretVault, SourceFetcher, UpstreamBudget}
import util.http.{Method, Response, Status, Url}
import util.nonempty.NonEmptyVector
import util.plugins.{CopyLimit, FetchOrder, FetchOutcome, PluginSet}
import util.plugins.guard.PluginLog
import util.storage.Content

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

final class PluginHarnessSuite extends FunSuite:
  private val kit = Plugin.Info.Id("testkit-probe")
  private val site = PluginHarness.Site(
    environment = Map.empty,
    clock = Clock.fixed(Instant.parse("2026-12-05T12:00:00Z"), ZoneOffset.UTC),
    budget = Duration.ofSeconds(5L),
    loader = getClass.getClassLoader,
    host = PluginHarness.Host.none,
    largest = CopyLimit(1048576L)
  )
  private val entry = Url("https://zq.example/entry")
  private val opened = Response(Status(200), Vector.empty, Content.utf8("ok"))

  test("the full chain asks an unauthorised fetcher only when both the path and the person allow it"):
    val wanted = SourceFetcher
      .Work(None, None, None, None, None, None, None, Vector.empty, None)
      .modify(_.format)
      .setTo(Some(SourceFetcher.Work.Format("epub")))
    val seen = PluginHarness.run(kit, PluginHarness.Block(""), HttpMode.Stub(Map(entry -> opened)), site) { harness =>
      val order = Vector(Registry.Id("probe-paced"))
      val legal = harness.acquire(order, wanted)
      val withheld = harness.acquire(order, wanted, FetchOrder.Path.AnyAllowed, FetchOrder.Unauthorised.Withheld)
      val requestsBefore = harness.requests.count(_.url == entry)
      val allowed = harness.acquire(order, wanted, FetchOrder.Path.AnyAllowed, FetchOrder.Unauthorised.Allowed)
      (legal, withheld, requestsBefore, allowed, harness.requests.filter(_.url == entry))
    }
    val (legal, withheld, requestsBefore, allowed, requests) = seen.fold(problems => fail(problems.toString), identity)
    Vector(legal, withheld).foreach {
      case FetchOutcome.Missing(_)             => ()
      case found @ FetchOutcome.Found(_, _, _) => fail(found.toString)
    }
    assertEquals(requestsBefore, 0)
    allowed match
      case FetchOutcome.Found(by, file, _) =>
        assertEquals(by, Registry.Id("probe-paced"))
        assertEquals(file.extension, SourceFetcher.File.Extension("epub"))
      case FetchOutcome.Missing(answers) => fail(answers.toString)
    assertEquals(requests, Vector(PluginHarness.Request(Method.Get, entry)))

  test("the host paces a plugin by its own key and interval with a virtual clock: nothing sleeps"):
    val wanted = SourceFetcher.Work(None, None, None, None, None, None, None, Vector.empty, None)
    val seen = PluginHarness.run(kit, PluginHarness.Block(""), HttpMode.Stub(Map(entry -> opened)), site) { harness =>
      val answers = Vector.fill(3)(harness.fetch(Registry.Id("probe-paced"), wanted))
      (answers.map(_.isRight), harness.waits, harness.log)
    }
    assertEquals(
      seen,
      Right(
        (
          Vector.fill(3)(true),
          Vector(Duration.ofSeconds(10L), Duration.ofSeconds(10L)),
          Vector(
            LogLine(PluginLog.Level.Info, PluginLog.Text("testkit-probe: quiet")),
            LogLine(PluginLog.Level.Info, PluginLog.Text("testkit-probe: waited 0")),
            LogLine(PluginLog.Level.Info, PluginLog.Text("testkit-probe: waited 10000")),
            LogLine(PluginLog.Level.Info, PluginLog.Text("testkit-probe: waited 10000"))
          )
        )
      )
    )

  test("a query credential reaches the wire as a hidden parameter: the recorded request holds no secret"):
    val wanted = SourceFetcher.Work(None, None, None, None, None, None, None, Vector.empty, None)
    val seen = PluginHarness.run(
      kit,
      PluginHarness.Block("api-key = \"value:zq-secret\""),
      HttpMode.Stub(Map(entry -> opened)),
      site
    ) { harness =>
      val found = harness.fetch(Registry.Id("probe-paced"), wanted).map {
        case SourceFetcher.Fetched.Found(file) => file.extension
        case other @ (SourceFetcher.Fetched.Miss(_, _) | SourceFetcher.Fetched.Refused(_, _) |
            SourceFetcher.Fetched.Elsewhere(_) | SourceFetcher.Fetched.AfterCopies(_, _)) =>
          fail(other.toString)
      }
      (found, harness.requests)
    }
    assertEquals(
      seen,
      Right((Right(SourceFetcher.File.Extension("epub")), Vector(PluginHarness.Request(Method.Get, entry))))
    )
    assert(!seen.toString.contains("zq-secret"))
    val unset = PluginHarness.run(
      kit,
      PluginHarness.Block("api-key = \"env:ZQ_UNSET_KEY\""),
      HttpMode.Stub(Map(entry -> opened)),
      site
    )(_.status)
    assert(unset.exists(_ != PluginSet.Status.Registered), unset.toString)

  test("a chain shares memoized replies and failures; the next run starts a fresh memo"):
    val bare = SourceFetcher.Work(None, None, None, None, None, None, None, Vector.empty, None)
    val url = Url("https://zq.example/memo/")
    Vector(Map(url -> opened), Map.empty[Url, Response]).foreach { replies =>
      val seen = PluginHarness.run(kit, PluginHarness.Block(""), HttpMode.Stub(replies), site) { harness =>
        val order = Vector(Registry.Id("probe-memo-first"), Registry.Id("probe-memo-second"))
        val _ = harness.acquire(order, bare)
        val first = harness.requests
        val _ = harness.acquire(order, bare)
        (first, harness.requests)
      }
      assertEquals(
        seen,
        Right((Vector(PluginHarness.Request(Method.Get, url)), Vector.fill(2)(PluginHarness.Request(Method.Get, url))))
      )
    }

  test("a plugin registers with its settings over its defaults; its log lines, vaults and requests are shown"):
    val seen = PluginHarness.run(kit, PluginHarness.Block("loud = true"), HttpMode.Stub(Map(entry -> opened)), site) {
      harness =>
        val resolved = harness.resolve(Registry.Id("probe"), SecretVault.Reference("entry"))
        (
          harness.status,
          harness.log,
          resolved.map(_.verifies(SecretVault.Revealed("opened"))(_ == _)),
          harness.requests
        )
    }
    assertEquals(
      seen,
      Right(
        (
          PluginSet.Status.Registered,
          Vector(LogLine(PluginLog.Level.Info, PluginLog.Text("testkit-probe: LOUD"))),
          Right(true),
          Vector(PluginHarness.Request(Method.Get, entry))
        )
      )
    )

  test("an upstream that answers 404 reaches the plugin as not found; a vault it did not register is refused"):
    val seen = PluginHarness.run(kit, PluginHarness.Block(""), HttpMode.offline, site) { harness =>
      (
        harness.log,
        harness.resolve(Registry.Id("probe"), SecretVault.Reference("entry")).isLeft,
        harness.resolve(Registry.Id("elsewhere"), SecretVault.Reference("entry"))
      )
    }
    assertEquals(
      seen,
      Right(
        (
          Vector(LogLine(PluginLog.Level.Info, PluginLog.Text("testkit-probe: quiet"))),
          true,
          Left(NonEmptyVector.one(TestkitProblem.NoVault(Registry.Id("elsewhere"))))
        )
      )
    )

  test("a source fetcher fetches through the guard: a found copy, a miss without its identifier, an unknown id"):
    val pdf = Url("https://zq.example/pdf")
    val bare = SourceFetcher.Work(None, None, None, None, None, None, None, Vector.empty, None)
    val preprint = SourceFetcher.Work(
      None,
      Some(SourceFetcher.Work.Arxiv("2401.00001")),
      None,
      None,
      None,
      None,
      None,
      Vector.empty,
      None
    )
    val copy = Content.utf8("%PDF-1.5\n" + "x" * 2048)
    val answer = Response(Status(200), Vector.empty, copy)
    val seen = PluginHarness.run(kit, PluginHarness.Block(""), HttpMode.Stub(Map(pdf -> answer)), site) { harness =>
      (
        harness.fetch(Registry.Id("probe-fetcher"), preprint).map {
          case SourceFetcher.Fetched.Found(file) => file.bytes.plain.toVector
          case other @ (SourceFetcher.Fetched.Miss(_, _) | SourceFetcher.Fetched.Refused(_, _) |
              SourceFetcher.Fetched.Elsewhere(_) | SourceFetcher.Fetched.AfterCopies(_, _)) =>
            fail(other.toString)
        },
        harness.fetch(Registry.Id("probe-fetcher"), bare),
        harness.fetch(Registry.Id("elsewhere"), bare).left.map(_.head),
        harness.log.map(_.text)
      )
    }
    assertEquals(
      seen,
      Right(
        (
          Right(copy.toBytes.toVector),
          Right(
            SourceFetcher.Fetched.Miss(
              SourceFetcher.Absence.NoIdentifier,
              Plugin.Failure.Invalid(Plugin.Failure.Field("arxiv"))
            )
          ),
          Left(TestkitProblem.NoFetcher(Registry.Id("elsewhere"))),
          Vector(PluginLog.Text("testkit-probe: quiet"), PluginLog.Text("testkit-probe: asking"))
        )
      )
    )

  test("a plugin the class path does not hold, or a block that is not HOCON, is refused before anything runs"):
    val missing = Plugin.Info.Id("kit-absent")
    assertEquals(
      PluginHarness.run(missing, PluginHarness.Block(""), HttpMode.offline, site)(_.status),
      Left(NonEmptyVector.one(TestkitProblem.Missing(missing)))
    )
    assertEquals(
      PluginHarness.run(kit, PluginHarness.Block("loud = {"), HttpMode.offline, site)(_.status),
      Left(NonEmptyVector.one(TestkitProblem.Unparsed(kit)))
    )

  test("a block that disables the plugin leaves it unregistered, which is a status and not a refusal"):
    assertEquals(
      PluginHarness.run(kit, PluginHarness.Block("enabled = false"), HttpMode.offline, site)(_.status),
      Right(PluginSet.Status.Disabled)
    )

  test("a host budget is shared across fetches; refusals send nothing and every sent call is observed"):
    val purposes = AtomicReference(Vector.empty[UpstreamBudget.Purpose])
    val replies = AtomicReference(Vector.empty[Either[Plugin.Failure, Http.Answer.Status]])
    val allowance = new UpstreamBudget:
      def take(purpose: UpstreamBudget.Purpose): Either[Plugin.Failure, Unit] =
        val taken = purposes.updateAndGet(_ :+ purpose)
        if taken.size <= 2 then Right(()) else Left(Plugin.Failure.RateLimited(None))

      def observe(answer: Either[Plugin.Failure, Http.Answer]): Unit =
        val _ = replies.updateAndGet(_ :+ answer.map(_.status))
    val lender = new UpstreamBudget.Lender:
      def budget(upstream: UpstreamBudget.Upstream): UpstreamBudget = allowance
    val budgeted = site.modify(_.budgets).setTo(lender)
    val bare = SourceFetcher.Work(None, None, None, None, None, None, None, Vector.empty, None)
    val seen = PluginHarness.run(kit, PluginHarness.Block(""), HttpMode.Stub(Map(entry -> opened)), budgeted) {
      harness =>
        val answers = Vector.fill(3)(harness.fetch(Registry.Id("probe-budget"), bare))
        (answers.last, harness.requests.size)
    }
    assertEquals(
      seen,
      Right((Right(SourceFetcher.Fetched.Miss(SourceFetcher.Absence.RateLimited, Plugin.Failure.RateLimited(None))), 2))
    )
    assertEquals(purposes.get(), Vector.fill(3)(UpstreamBudget.Purpose.Lookup))
    assertEquals(replies.get(), Vector.fill(2)(Right(Http.Answer.Status(200))))

  test("a missing host budget is withheld; a throttled request is reported to a supplied budget"):
    val bare = SourceFetcher.Work(None, None, None, None, None, None, None, Vector.empty, None)
    val missing = PluginHarness.run(kit, PluginHarness.Block(""), HttpMode.offline, site) { harness =>
      (harness.fetch(Registry.Id("probe-budget"), bare), harness.requests)
    }
    assertEquals(
      missing,
      Right(
        (
          Right(
            SourceFetcher.Fetched
              .Miss(SourceFetcher.Absence.RateLimited, Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
          ),
          Vector.empty
        )
      )
    )
    val observed = AtomicReference(Vector.empty[Either[Plugin.Failure, Http.Answer.Status]])
    val allowance = new UpstreamBudget:
      def take(purpose: UpstreamBudget.Purpose): Either[Plugin.Failure, Unit] = Right(())
      def observe(answer: Either[Plugin.Failure, Http.Answer]): Unit =
        val _ = observed.updateAndGet(_ :+ answer.map(_.status))
    val lender = new UpstreamBudget.Lender:
      def budget(upstream: UpstreamBudget.Upstream): UpstreamBudget = allowance
    val budgeted = site.modify(_.budgets).setTo(lender)
    val limited = Response(Status(429), Vector.empty, Content.utf8("slow down"))
    val answered =
      PluginHarness.run(kit, PluginHarness.Block(""), HttpMode.Stub(Map(entry -> limited)), budgeted) { harness =>
        harness.fetch(Registry.Id("probe-budget"), bare)
      }
    assert(answered.isRight)
    assertEquals(observed.get(), Vector(Left(Plugin.Failure.RateLimited(None))))
