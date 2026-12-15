package histmersion.enforcement

import sbt.*
import sbt.Keys.*

object MigrationIndex {
  val location: String = "db/migration"

  def migrations(root: File, parts: Seq[Part]): Seq[(String, File)] =
    parts
      .filter(_.kind == PartKind.Infra)
      .flatMap { part =>
        val directory = root / part.directory / "src" / "main" / "resources" / location
        (directory ** "*.sql")
          .get()
          .filter(file => file.isFile && file.getName.endsWith(".sql"))
          .map(part.id -> _)
      }

  def ordered(found: Seq[(String, File)]): Seq[(String, File)] = {
    val violations = Migrations.violations(found.map { case (owner, file) => owner -> file.toPath })
    if violations.nonEmpty then throw new MessageOnlyException(violations.mkString("\n"))
    found.sortBy { case (_, file) => (BigInt(file.getName.drop(1).takeWhile(_.isDigit)), file.getName) }
  }

  val settings: Seq[Setting[?]] = Seq(
    Compile / resourceGenerators += Def.task {
      val out = (Compile / resourceManaged).value / location / "index.txt"
      val found = ordered(migrations((ThisBuild / baseDirectory).value, Architecture.parts))
      val local = (Compile / resourceDirectory).value / location
      val copied = found.collect {
        case (owner, source) if owner != Migrations.pinnedHome || source.getParentFile != local =>
          source -> (out.getParentFile / source.getName)
      }
      val stale = Option(out.getParentFile.listFiles()).toSeq.flatten
        .filter(file => file.getName.endsWith(".sql") && !copied.exists(_._2 == file))
      IO.delete(stale)
      copied.foreach { case (source, destination) => IO.copyFile(source, destination) }
      IO.write(out, found.map(_._2.getName).mkString("", "\n", "\n"))
      out +: copied.map(_._2)
    }.taskValue
  )
}
