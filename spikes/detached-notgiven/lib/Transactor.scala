package spike.tx

import scala.util.NotGiven

final class ReadTx private[tx] ()

trait Detached[A]

object Detached:
  private object Witness extends Detached[Any]
  private def witness[A]: Detached[A] = Witness.asInstanceOf[Detached[A]]

  given Detached[Unit] = witness
  given Detached[Boolean] = witness
  given Detached[Int] = witness
  given Detached[Long] = witness
  given Detached[String] = witness
  given [A: Detached] => Detached[Option[A]] = witness
  given [A: Detached] => Detached[List[A]] = witness
  given [A: Detached] => Detached[Vector[A]] = witness
  given [A: Detached, B: Detached] => Detached[(A, B)] = witness
  given [A <: Product] => (m: scala.deriving.Mirror.ProductOf[A]) => (fields: Detached.All[m.MirroredElemTypes])
    => Detached[A] = witness

  trait All[T <: Tuple]
  object All:
    given All[EmptyTuple] = new All[EmptyTuple] {}
    given [H: Detached, T <: Tuple: All] => All[H *: T] = new All[H *: T] {}

final class Transactor:
  def read[A: Detached](work: ReadTx ?=> A)(using NotGiven[ReadTx]): A = work(using new ReadTx())

object Http:
  def get(url: String)(using NotGiven[ReadTx]): String = url
