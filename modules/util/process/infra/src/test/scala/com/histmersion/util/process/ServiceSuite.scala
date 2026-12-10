package com.histmersion.util.process

import com.histmersion.util.runtime.Scope
import com.histmersion.util.storage.{Content, Directory, Files, Key, Location, Root}
import java.io.IOException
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

  test("stopping while the output consumer is paused permits the next pipe read to finish"):
    val ready = CountDownLatch(1)
    val resume = CountDownLatch(1)
    val result = Scope.supervised {
      Processes
        .launching(Map.empty)
        .service(
          launch(Argument("trap '' TERM; printf ready; exec sleep 30")),
          _ =>
            ready.countDown()
            assert(resume.await(5L, TimeUnit.SECONDS))
        ) {
          assert(ready.await(5L, TimeUnit.SECONDS))
          val service = summon[Service]
          try service.stop()
          finally resume.countDown()
          service.await()
        }
    }
    assert(result.exists(_.verdict == ExitCode.Verdict.NonZero))

  test("an output consumer failure after stop remains an error"):
    val ready = CountDownLatch(1)
    val resume = CountDownLatch(1)
    val failure = intercept[IOException] {
      Scope.supervised {
        Processes
          .launching(Map.empty)
          .service(
            launch(Argument("trap '' TERM; printf ready; exec sleep 30")),
            _ =>
              ready.countDown()
              assert(resume.await(5L, TimeUnit.SECONDS))
              throw IOException("consumer failed")
          ) {
            assert(ready.await(5L, TimeUnit.SECONDS))
            val service = summon[Service]
            try service.stop()
            finally resume.countDown()
            service.await()
          }
      }
    }
    assertEquals(failure.getMessage, "consumer failed")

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

  test("a service runs in the directory granted by storage"):
    val store: Files = Files.mount(Location.Scratch, Root("target/service-directory")).getOrElse(fail("no root"))
    val result = store.temporary {
      val lent = summon[Files]
      assertEquals(lent.write(Key("marker"), Content.utf8("granted directory")), Right(()))
      Scope.supervisedWith(lent) {
        val output = AtomicReference("")
        val exit = lent.directory(Key.Root) {
          Processes
            .launching(Map.empty)
            .service(
              launch(Argument("cat marker")),
              content => { val _ = output.updateAndGet(_ + content.text) },
              summon[Directory]
            )(summon[Service].await())
        }
        assertEquals(exit, Right(Right(ExitCode(0))))
        assertEquals(output.get(), "granted directory")
      }
    }
    assertEquals(result, Right(()))
