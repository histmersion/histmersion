import java.nio.file.{Files, Path}

object AddMergeApplyDetail:
  private val field = "(?m)^([ \\t]+)media = ([^\\n]+),\\n\\1planHash =".r
  private val paths = Vector(
    "modules/media/surface/src/main/scala/com/histmersion/domain/media/imports/ImportJobPresentation.scala",
    "modules/media/surface/src/main/scala/com/histmersion/domain/media/covers/CoverReports.scala",
    "modules/library/wire/src/main/scala/com/histmersion/api/library/acquisition/Rechecked.scala",
    "modules/catalogue/surface/src/main/scala/com/histmersion/domain/catalogue/events/EventsJobRunner.scala",
    "modules/catalogue/surface/src/main/scala/com/histmersion/domain/catalogue/gazetteer/CatalogueJobs.scala",
    "modules/catalogue/surface/src/main/scala/com/histmersion/domain/catalogue/gazetteer/GazetteerControllers.scala",
    "modules/server/src/test/scala/com/histmersion/server/BasemapJobKindsOracleSuite.scala",
    "modules/server/src/main/scala/com/histmersion/server/RefineSites.scala",
    "modules/util/basemap/surface/src/main/scala/com/histmersion/util/basemap/BasemapControllers.scala",
    "modules/util/data/surface/src/main/scala/com/histmersion/util/data/maintenance/VacuumJobs.scala"
  ).map(Path.of(_))

  def rewritten(source: String): String =
    if source.contains("mergeApply =") then source
    else
      field.replaceAllIn(
        source,
        matched =>
          java.util.regex.Matcher.quoteReplacement(
            s"${matched.group(1)}mergeApply = None,\n${matched.group(1)}media = ${matched.group(2)},\n${matched.group(1)}planHash ="
          )
      )

  def main(arguments: Array[String]): Unit =
    val fixtures = Path.of("tools/refactor/merge-apply-detail-fixture")
    val before = Files.readString(fixtures.resolve("before.scala.txt"))
    val after = Files.readString(fixtures.resolve("after.scala.txt"))
    require(rewritten(before) == after, "merge apply detail fixture differs")
    require(rewritten(after) == after, "merge apply detail rewrite is not idempotent")
    if arguments.toVector != Vector("--test") then
      require(arguments.toVector == Vector("--write"), "use --test or --write")
      paths.foreach { path =>
        val source = Files.readString(path)
        require(source.contains("JobDetail("), s"no JobDetail in $path")
        val updated = rewritten(source)
        require(updated.contains("mergeApply = None"), s"no recognized detail fields in $path")
        val _ = Files.writeString(path, updated)
      }
