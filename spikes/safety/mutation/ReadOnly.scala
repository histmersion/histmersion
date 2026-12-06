package safety.mutation

object ReadOnly:
  def forbidden(ref: Ref): Unit = ref.set(1)
