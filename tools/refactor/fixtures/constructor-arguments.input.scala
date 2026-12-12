final class Batch(endpoint: String, page: Long, window: Long = 1L)
object Settings:
  final case class Links(home: String, record: String)

object Calls:
  val short = Batch("url", 10L)
  val named = Batch(endpoint = "url", page = 10L)
  val complete = Batch("url", 10L, 20L)
  val links = Settings.Links("home", "record")
