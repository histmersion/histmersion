package com.histmersion.util.plugins.guard

import com.histmersion.domain.kernel.problem.{Fault, Outcome}
import com.histmersion.plugin.api.Plugin
import munit.FunSuite

final class PluginCallSuite extends FunSuite:
  private val call = PluginCall(Plugin.Info.Id("zq-plugin"))

  private def judged[A](answer: => Either[Plugin.Failure, A]): Either[Vector[PluginCall.Problem], A] =
    call.guarded(answer).left.map(_.toVector.collect { case problem: PluginCall.Problem => problem })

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
        Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)
      ).map(failure => PluginCall.Problem.Failed(Plugin.Info.Id("zq-plugin"), failure).outcome),
      Vector(Outcome.Unreachable, Outcome.Unavailable, Outcome.Refused, Outcome.NotFound, Outcome.Usage, Outcome.Fault)
    )

  test("an exception and a linkage error out of a plugin are contained as faults, naming the plugin"):
    assertEquals(
      judged[String](throw IllegalStateException("zq broke")),
      Left(
        Vector(
          PluginCall.Problem.Threw(
            Plugin.Info.Id("zq-plugin"),
            Fault(Fault.Failure("java.lang.IllegalStateException"), Some(Fault.Detail("zq broke")))
          )
        )
      )
    )
    assertEquals(
      judged[String](throw NoClassDefFoundError("com/zq/Gone")),
      Left(
        Vector(
          PluginCall.Problem.Unlinked(
            Plugin.Info.Id("zq-plugin"),
            Fault(Fault.Failure("java.lang.NoClassDefFoundError"), Some(Fault.Detail("com/zq/Gone")))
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
