package safety.genericconstructor

import java.util.concurrent.atomic.AtomicReference

object GenericConstructor:
  def make: AtomicReference[Int] = new AtomicReference[Int](0)
