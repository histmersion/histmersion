package spike.use

import spike.caps.*

object Valid:
  def forks(): Int =
    Scope.supervised:
      val a = Scope.fork(20)
      val b = Scope.fork(22)
      a.join() + b.join()

  def readThenWrite(transactor: Transactor): Int =
    Composition.run:
      val title = transactor.read(summon[ReadTx].connection.length)
      summon[Files].write("out.txt", title.toString)
      title

  def processResult(): String =
    Processes.session("ocr")(summon[ProcessSession].send("page 1"))

  def request(): String =
    Operations.handle[String, String](summon[Granted[String]].toString)

  def secretLength(secret: Secret[String]): Secret[Int] = secret.map(_.length)

  def forkUsesIoButNoTx(): Unit =
    Composition.run:
      Scope.supervised:
        Scope.fork(summon[Files].write("a", "b")).join()
