import scala.concurrent.{Future, Promise}
import scala.concurrent.duration.Duration

final class NeverSuite extends munit.FunSuite {
  override def munitTimeout: Duration = Duration.Inf

  test("never completes") {
    Promise[Unit]().future
  }
}
