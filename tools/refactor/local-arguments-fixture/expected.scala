//> using scala 3.7.4

object LocalArgumentsFixture:
  def pair(first: Int, second: Int = 2): Int = first + second
  def nested(first: Int, second: Int = 3): Int = first * second
  def spread(first: Int, second: Int, rest: String*): Int = first + second + rest.size
  val one = pair(first = 1, second = 2)
  val two = pair(first = 1, second = 4)
  val three = pair(first = nested(first = 2, second = 3), second = 5)
  val four = LocalArgumentsFixture.pair(1)
  val five = spread(first = 1, second = 2, "three", "four", "five")
