package spike.caps

import scala.caps.{any, Classifier, Control, SharedCapability}

trait Tx extends SharedCapability, Classifier
trait Io extends SharedCapability, Classifier
trait Authority extends SharedCapability, Classifier

final class Scope private[caps] (val underlying: ox.Ox) extends SharedCapability

final class Fork[A] private[caps] (underlying: ox.Fork[A]):
  def join(): A = underlying.join()

object Scope:
  def supervised[A](body: Scope ?=> A): A =
    ox.supervised(body(using new Scope(summon[ox.Ox])))

  def fork[A](body: ->{any.except[Control].except[Tx]} A)(using scope: Scope): Fork[A]^{scope} =
    new Fork(ox.fork(body)(using scope.underlying))

final class ReadTx private[caps] (val connection: String) extends Tx:
  def query(sql: String): Int = sql.length + connection.length
  def rowsTracked(): Iterator[String]^{this} = Iterator(connection)
  def rowsUntracked(): Iterator[String] = Iterator(connection)
  val jdbc: java.sql.Connection | Null = null
final class WriteTx private[caps] (val connection: String) extends Tx

final class Transactor private (url: String):
  def read[A](work: ReadTx ?->{any.except[Io]} A): A = work(using new ReadTx(url))

object Transactor:
  def apply(url: String): Transactor = new Transactor(url)

final class Files private[caps] () extends Io:
  def write(path: String, text: String): Unit = ()

final class Http private[caps] () extends Io:
  def get(url: String): String = url

object Composition:
  def run[A](body: (Files, Http) ?=> A): A = body(using new Files(), new Http())

final class ProcessSession private[caps] (val tool: String) extends SharedCapability:
  def send(line: String): String = line

object Processes:
  def session[A](tool: String)(work: ProcessSession^ ?=> A): A = work(using new ProcessSession(tool))

final class Granted[P] private[caps] () extends Authority

object Operations:
  def handle[P, A](body: Granted[P] ?=> A): A = body(using new Granted[P]())

final class Secret[A] private (private val value: A):
  def map[B](f: A -> B): Secret[B] = new Secret(f(value))
  def reveal(using Secret.Use): A = value
  override def toString: String = "Secret(***)"

object Secret:
  final class Use private[caps] ()
  def apply[A](value: A): Secret[A] = new Secret(value)
