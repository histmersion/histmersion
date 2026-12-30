package com.histmersion
package util.plugins.guard

import domain.kernel.problem.{Fault, Outcome}
import plugin.api.Plugin
import util.plugins.ProviderCalled

import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.concurrent.{CountDownLatch, TimeUnit}

final class PluginCallSuite extends FunSuite:
  private val limit = Duration.ofMillis(200L)
  private val clock = Clock.fixed(Instant.parse("2026-12-05T12:00:00Z"), ZoneOffset.UTC)

  private def judged[A](answer: => Either[Plugin.Failure, A]): Either[Vector[PluginCall.Problem], A] =
    PluginCall(Plugin.Info.Id("zq-plugin"), limit, clock, ProviderCalled.Journal.none)
      .guarded(ProviderCalled.Operation.register)(answer)
      .left
      .map(_.toVector.collect { case problem: PluginCall.Problem => problem })

  test("an answer passes through; a failure the plugin chose is named with its plugin and outcome"):
    assertEquals(judged(Right("found")), Right("found"))
    assertEquals(
      judged(Left(Plugin.Failure.NotFound)),
      Left(Vector(PluginCall.Problem.Failed(Plugin.Info.Id("zq-plugin"), Plugin.Failure.NotFound)))
    )
    assertEquals(
      Vector(
        Plugin.Failure.Unreachable,
        Plugin.Failure.RateLimited(Some(Plugin.Failure.Seconds(30L))),
        Plugin.Failure.Refused(Plugin.Failure.Reason("lending only")),
        Plugin.Failure.NotFound,
        Plugin.Failure.Invalid(Plugin.Failure.Field("per-host")),
        Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled),
        Plugin.Failure.Unreadable(Plugin.Failure.Reason("an unreadable record"))
      ).map(failure => PluginCall.Problem.Failed(Plugin.Info.Id("zq-plugin"), failure).outcome),
      Vector(
        Outcome.Unreachable,
        Outcome.Unavailable,
        Outcome.Refused,
        Outcome.NotFound,
        Outcome.Usage,
        Outcome.Fault,
        Outcome.Fault
      )
    )

  test("an exception and a linkage error out of a plugin are contained as faults, naming the plugin"):
    def named(
        problems: Vector[PluginCall.Problem]
    ): Vector[(String, Plugin.Info.Id, Fault.Failure, Option[Fault.Detail])] =
      problems.collect {
        case PluginCall.Problem.Threw(plugin, Fault(failure, detail, _))    => ("threw", plugin, failure, detail)
        case PluginCall.Problem.Unlinked(plugin, Fault(failure, detail, _)) => ("unlinked", plugin, failure, detail)
      }
    assertEquals(
      judged[String](throw IllegalStateException("zq broke")).left.map(named),
      Left(
        Vector(
          (
            "threw",
            Plugin.Info.Id("zq-plugin"),
            Fault.Failure("java.lang.IllegalStateException"),
            Some(Fault.Detail("zq broke"))
          )
        )
      )
    )
    assertEquals(
      judged[String](throw NoClassDefFoundError("com/zq/Gone")).left.map(named),
      Left(
        Vector(
          (
            "unlinked",
            Plugin.Info.Id("zq-plugin"),
            Fault.Failure("java.lang.NoClassDefFoundError"),
            Some(Fault.Detail("com/zq/Gone"))
          )
        )
      )
    )
    assertEquals(
      judged[String](throw AbstractMethodError()).left.map(_.map(_.outcome)),
      Left(Vector(Outcome.Fault))
    )

  test("a missing answer, or a missing value inside one, is a fault"):
    assertEquals(
      judged(Option.empty[Either[Plugin.Failure, String]].orNull),
      Left(Vector(PluginCall.Problem.Unanswered(Plugin.Info.Id("zq-plugin"))))
    )
    assertEquals(
      judged(Right(Option.empty[String].orNull)),
      Left(Vector(PluginCall.Problem.Unanswered(Plugin.Info.Id("zq-plugin"))))
    )

  test("a call past its time budget is abandoned, interrupted and answered as unavailable"):
    val never = CountDownLatch(1)
    val interrupted = CountDownLatch(1)
    val answer = judged[String] {
      try
        never.await()
        Right("late")
      catch
        case _: InterruptedException =>
          interrupted.countDown()
          Right("interrupted")
    }
    assertEquals(answer, Left(Vector(PluginCall.Problem.Overran(Plugin.Info.Id("zq-plugin"), limit))))
    assertEquals(answer.left.map(_.map(_.outcome)), Left(Vector(Outcome.Unavailable)))
    assert(interrupted.await(10, TimeUnit.SECONDS), "the overrunning call was not interrupted")

  test("every call is recorded as a ProviderCalled with its operation and outcome"):
    val journal = ProviderCalled.Journal.Kept()
    val call = PluginCall(Plugin.Info.Id("zq-plugin"), limit, clock, journal)
    val _ = call.guarded(ProviderCalled.Operation.describe)(Right("described"))
    val _ = call.guarded(ProviderCalled.Operation.register)(Left(Plugin.Failure.Unreachable))
    assertEquals(
      journal.all,
      Vector(
        ProviderCalled(Plugin.Info.Id("zq-plugin"), ProviderCalled.Operation.describe, Duration.ZERO, None),
        ProviderCalled(
          Plugin.Info.Id("zq-plugin"),
          ProviderCalled.Operation.register,
          Duration.ZERO,
          Some(Outcome.Unreachable)
        )
      )
    )
