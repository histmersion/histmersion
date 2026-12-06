package safety.mutation

object Aliased:
  def overwrite(input: Ref, output: Ref^): Unit = output.set(input.get)
  def forbidden(): Unit =
    val ref = Ref(0)
    overwrite(ref, ref)
