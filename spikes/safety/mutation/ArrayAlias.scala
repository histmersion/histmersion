package safety.mutation

object ArrayAlias:
  def write(input: Array[Int]^, output: Array[Int]^): Unit = output(0) = input(0)
  def forbidden(): Unit =
    val array = Array(1)
    write(array, array)
