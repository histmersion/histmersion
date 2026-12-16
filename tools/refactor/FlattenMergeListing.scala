import java.nio.file.{Files, Path}

object FlattenMergeListing:
  private val paths = Vector(
    "modules/util/data/wire/src/main/scala/com/histmersion/api/data/exchange/MergeHistory.scala",
    "modules/util/data/wire/src/main/scala/com/histmersion/api/data/exchange/MergeMarkdown.scala",
    "modules/util/data/wire/src/main/scala/com/histmersion/api/data/exchange/MergeOperations.scala",
    "modules/util/data/surface/src/main/scala/com/histmersion/util/data/exchange/HistoryControllers.scala"
  ).map(Path.of(_))

  private val replacements = Vector(
    "  @encodedName(\"MergeListing\")\n  final case class Listing(merges: Vector[Info]) derives KindlingsJsonValueCodec, KindlingsSchema\n\n" -> "",
    "case List(value: Listing)" -> "case List(value: Vector[Info])",
    "WireHistory.Listing(rows.map(encoding.info))" -> "rows.map(encoding.info)",
    "MergeHistory.Listing" -> "Vector[MergeHistory.Info]",
    "WireHistory.Listing" -> "Vector[WireHistory.Info]",
    "list(value.merges)" -> "list(value)",
    "MergeMarkdown.list(answer.merges)" -> "MergeMarkdown.list(answer)"
  )

  def rewritten(source: String): String =
    replacements.foldLeft(source)((text, replacement) => text.replace(replacement._1, replacement._2))

  def main(arguments: Array[String]): Unit =
    val fixtures = Path.of("tools/refactor/flat-merge-listing-fixture")
    val before = Files.readString(fixtures.resolve("before.scala.txt"))
    val after = Files.readString(fixtures.resolve("after.scala.txt"))
    require(rewritten(before) == after, "flat merge listing fixture differs")
    require(rewritten(after) == after, "flat merge listing rewrite is not idempotent")
    if arguments.toVector != Vector("--test") then
      require(arguments.toVector == Vector("--write"), "use --test or --write")
      paths.foreach { path =>
        val source = Files.readString(path)
        val updated = rewritten(source)
        require(!updated.contains("Listing"), s"an unrecognised listing remains in $path")
        val _ = Files.writeString(path, updated)
      }
