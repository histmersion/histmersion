object ReportedArgumentsFixture:
  final case class Word(plain: String)
  def within(asked: Vector[String], texts: Vector[String]): Boolean = asked.forall(texts.contains)
  def matches(host: String, entry: String): Boolean = host == entry
  def maybe(text: String): String = text
  val asked = Vector("a")
  val found = Vector(Vector("a")).filter(texts => within(asked = asked, texts = texts))
  val hosts = Vector("a").exists(matches(host = "a", _))
  val already = Vector(Vector("a")).filter(texts => within(asked = asked, texts = texts))
  val words = Vector(Word("a")).exists(word => matches(host = word.plain, entry = maybe("b")))
  val lines = matches(
    host = "a",
    entry = Vector("b").map { text =>
      text.trim
    }.mkString
  )
