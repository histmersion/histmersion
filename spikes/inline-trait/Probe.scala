package spike.inlinetrait

inline trait Newtype[A]:
  opaque type T = A
  protected def unwrap(value: T): A = value
  def wrap(value: A): T = value
  given CanEqual[T, T] = CanEqual.derived

type Title = Title.T
object Title extends Newtype[String]:
  extension (title: Title) def length: Int = unwrap(title).length

object Use:
  val title: Title = Title.wrap("Hattusa")
  def same(a: Title, b: Title): Boolean = a == b
