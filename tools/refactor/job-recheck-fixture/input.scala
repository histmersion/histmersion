object JobDetail:
  final case class Recheck(all: Recheck.All)
  object Recheck:
    type All = Boolean
object Recheck:
  val unchanged = "JobDetail.Recheck"
object Usage:
  val typed: Option[JobDetail.Recheck] = None
  val job = JobDetail.Recheck(true)
  val other = Recheck.unchanged
