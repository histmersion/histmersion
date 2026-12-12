final class Batch(endpoint: String, page: Long, window: Long = 1L)
object Settings:
  final case class Links(home: String, record: String)

object Calls:
  val short = Batch(endpoint = "url", page = 10L)
  val named = Batch(endpoint = "url", page = 10L)
  val complete = Batch(endpoint = "url", page = 10L, window = 20L)
  val links = Settings.Links(home = "home", record = "record")
