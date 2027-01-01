package histmersion.enforcement

import sbt.*

object LocalLimits {
  val ciVariable: String = "CI"
  val stainlessFork: Tags.Tag = Tags.Tag("stainless-fork")
  val localCompiles: Int = 3
  val localForkedTestGroups: Int = 2
  val ciForkedTestGroups: Int = 3
  val localStainlessForks: Int = 1
  val localStainlessHeap: String = "-Xmx4g"

  def onCi(environment: Map[String, String]): Boolean =
    environment.get(ciVariable).exists(_.trim.nonEmpty)

  def restrictions(environment: Map[String, String]): Seq[Tags.Rule] =
    if onCi(environment) then Seq(Tags.limit(Tags.ForkedTestGroup, ciForkedTestGroups))
    else
      Seq(
        Tags.limit(Tags.ForkedTestGroup, localForkedTestGroups),
        Tags.limit(Tags.Compile, localCompiles),
        Tags.limit(stainlessFork, localStainlessForks)
      )

  def linkerBatchMode(environment: Map[String, String]): Boolean = onCi(environment)

  def stainlessHeap(environment: Map[String, String]): Seq[String] =
    if onCi(environment) then Seq.empty else Seq(localStainlessHeap)
}
