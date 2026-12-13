object JobDetail:
  final case class RecheckJob(all: RecheckJob.All)
  object RecheckJob:
    type All = Boolean
object Recheck:
  val unchanged = "JobDetail.Recheck"
object Usage:
  val typed: Option[JobDetail.RecheckJob] = None
  val job = JobDetail.RecheckJob(true)
  val other = Recheck.unchanged
