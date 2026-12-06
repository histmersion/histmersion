package safety.mutation

object Consumed:
  def transfer(consume ref: Ref^): Ref^ = ref
  def forbidden(): Int =
    val ref = Ref(0)
    val moved = transfer(ref)
    moved.set(1)
    ref.get
