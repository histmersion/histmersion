package spike.hello

import spike.caps.*

@main def hello(): Unit =
  val sum = Scope.supervised:
    val a = Scope.fork(20)
    val b = Scope.fork(22)
    a.join() + b.join()
  val read = Transactor("jdbc:none").read(summon[ReadTx].query("select 1"))
  println(s"hello from a capture-checked native image: $sum $read")
