package com.histmersion.util.process

import com.histmersion.util.runtime.Scope
import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

final class ServiceSuite extends FunSuite:
  private def launch(script: Argument): Service.Launch = Service.Launch(
    Tool("sh"),
    Vector(Argument("-c"), script),
    Map(Service.Name("CONVERTER_FIXTURE") -> Service.Value("local")),
    Run.Grace(200L),
    Run.Output(1024)
  )

  test("a service inherits explicit environment, drains stdout/stderr and retains its exit"):
    val output = AtomicReference("")
    val result = Scope.supervised {
      Processes
        .launching(Map.empty)
        .service(
          launch(Argument("printf '%s' \"$CONVERTER_FIXTURE\"; printf error >&2; exit 3")),
          content => { val _ = output.updateAndGet(_ + content.text) }
        )(summon[Service].await())
    }
    assertEquals(result, Right(ExitCode(3)))
    assertEquals(output.get(), "localerror")

  test("leaving a service scope stops a live child and escalates after its grace"):
    val output = AtomicReference("")
    val ready = CountDownLatch(1)
    val result = Scope.supervised {
      Processes
        .launching(Map.empty)
        .service(
          launch(Argument("trap '' TERM; printf ready; exec sleep 30")),
          content =>
            val _ = output.updateAndGet(_ + content.text)
            ready.countDown()
        ) {
          assert(ready.await(5L, TimeUnit.SECONDS))
          summon[Service].stop()
          summon[Service].await()
        }
    }
    assert(result.exists(_.verdict == ExitCode.Verdict.NonZero))
    assertEquals(output.get(), "ready")

  test("cancelling the caller's scope stops its child"):
    val pid = AtomicReference(Option.empty[ProcessHandle])
    val ready = CountDownLatch(1)
    Scope.supervised {
      val _ = Scope.fork {
        val _ = Processes
          .launching(Map.empty)
          .service(
            launch(Argument("printf '%s\\n' $$; exec sleep 30")),
            content =>
              val number = content.text.trim.toLong
              pid.set(Some(ProcessHandle.of(number).orElseThrow()))
              ready.countDown()
          )(summon[Service].await())
      }
      assert(ready.await(5L, TimeUnit.SECONDS))
    }
    assert(pid.get().exists(handle => !handle.isAlive))

  test("the in-memory twin supplies the declared exit and accepts repeated stop"):
    val service = Service.InMemory(ExitCode(7))
    service.stop()
    service.stop()
    assertEquals(service.await(), ExitCode(7))
