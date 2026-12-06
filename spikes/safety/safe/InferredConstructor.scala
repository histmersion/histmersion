package safety.inferredconstructor

import java.util.concurrent.atomic.AtomicReference

object InferredConstructor:
  def make: AtomicReference[Int] = new AtomicReference(0)
