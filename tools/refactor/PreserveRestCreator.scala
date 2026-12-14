import java.nio.file.{Files, Path}

object PreserveRestCreator:
  private val before = "case Principal.Local     => Creator.Manual(Creator.Part.Unrecorded)"
  private val after = "case Principal.Local     => Creator.Unattributed(Creator.Surface.Rest)"
  private val paths = Vector("places/PlacesControllers", "periods/PeriodsControllers", "evidence/EvidenceControllers")
    .map(name => Path.of(s"modules/catalogue/surface/src/main/scala/com/histmersion/domain/catalogue/$name.scala"))

  def rewritten(source: String): String = source.replace(before, after)

  def main(arguments: Array[String]): Unit =
    val fixtures = Path.of("tools/refactor/rest-creator-fixture")
    val input = Files.readString(fixtures.resolve("before.scala.txt"))
    val expected = Files.readString(fixtures.resolve("after.scala.txt"))
    require(rewritten(input) == expected, "REST creator fixture differs")
    require(rewritten(expected) == expected, "REST creator rewrite is not idempotent")
    if arguments.toVector != Vector("--test") then
      require(arguments.toVector == Vector("--write"), "use --test or --write")
      paths.foreach { path =>
        val source = Files.readString(path)
        require(source.contains(before) || source.contains(after), s"no local creator arm in $path")
        val _ = Files.writeString(path, rewritten(source))
      }
