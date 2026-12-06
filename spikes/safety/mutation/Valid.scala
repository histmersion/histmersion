package safety.mutation

object Valid:
  def increment(ref: Ref^): Int =
    ref.set(ref.get + 1)
    ref.get
  def readBoth(first: Ref, second: Ref): Int = first.get + second.get
  def fresh(): Ref^ = Ref(0)
  def transfer(consume ref: Ref^): Ref^ = ref
