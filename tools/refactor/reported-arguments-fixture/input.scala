object ReportedArgumentsFixture:
  final case class Word(plain: String)
  def within(asked: Vector[String], texts: Vector[String]): Boolean = asked.forall(texts.contains)
  def matches(host: String, entry: String): Boolean = host == entry
  def maybe(text: String): String = text
  val asked = Vector("a")
  val found = Vector(Vector("a")).filter(texts => within(asked, texts))
  val hosts = Vector("a").exists(matches("a", _))
  val already = Vector(Vector("a")).filter(texts => within(asked = asked, texts))
  val words = Vector(Word("a")).exists(word => matches(word.plain, maybe("b")))
  val lines = matches(
    "a",
    Vector("b").map { text =>
      text.trim
    }.mkString
  )
