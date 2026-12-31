import java.util.concurrent.{CountDownLatch, TimeUnit}

import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.*

final class WaitingSuite extends munit.FunSuite {
  override def munitTimeout: Duration = 2.seconds

  private val released = new CountDownLatch(1)

  test("waits on a latch past its timeout") {
    Future(WaitingSuite.parkedOn(released))(using ExecutionContext.global)
  }

  test("keeps the JVM busy while the dump is taken") {
    Thread.sleep(8000)
  }

  test("releases the latch afterwards") {
    released.countDown()
  }
}

object WaitingSuite {
  def parkedOn(latch: CountDownLatch): Unit = {
    latch.await(30, TimeUnit.SECONDS)
    ()
  }
}
