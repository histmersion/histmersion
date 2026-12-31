final class ThrowingSuite extends munit.FunSuite {
  val broken: Int = throw new IllegalStateException("thrown while the suite is constructed")

  test("is never reached") {
    assertEquals(broken, 0)
  }
}
