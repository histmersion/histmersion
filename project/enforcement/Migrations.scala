package histmersion.enforcement

import java.nio.file.{Files, Path}
import java.security.MessageDigest

object Migrations {
  val pins: Map[String, String] = Map(
    "V109__schema.sql" -> "2e4fdc1fc6ff7e385d3b8618a92176305889e247c103ba3b819402cd7daabff4",
    "V110__problems_as_entries.sql" -> "f4fbd9f459b147b1f99b384fc07f46f3e6485100918fadcacd8840c42b29c91e",
    "V111__structured_log.sql" -> "dbca31b4856aff52e726548af2eb1df00ca6f636cf7d3a7c7a1bb41fb8e8c799",
    "V112__acquire_attempts.sql" -> "0cf3ac81192d053ee33b6ef77df4b2cbc6e6c390a239288b8f393938056defe6",
    "V113__queue_creator_actor.sql" -> "ddf236cd2458c958c336ea45c91d4e69b15468a937ac2260f20a7d5cf3a86b71",
    "V115__record_creators.sql" -> "7fdf7a46d2846c974ca2b7002799cf56dae3c8a28eb0ca83ea851f6296dea99b",
    "V116__record_creators_required.sql" -> "196ec271c5bab13aa46a637d44959306ef1bdb28fdfd0b94849a4441fc22b239"
  )

  val pinnedHome: String = "util-database-infra"
  val firstNew: Int = 117

  private val newName = """V(\d+)__([a-z]+)_[a-z0-9_]+\.sql""".r

  def sha256(file: Path): String =
    MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)).map(b => f"${b & 0xff}%02x").mkString

  def violations(found: Seq[(String, Path)]): Seq[String] = {
    val byName = found.groupBy { case (_, file) => file.getFileName.toString }
    val duplicateNames = byName.collect {
      case (name, copies) if copies.size > 1 =>
        s"[E-MIG] $name exists ${copies.size} times: a migration version is unique across the build"
    }
    val versions = found.flatMap { case (owner, file) =>
      val name = file.getFileName.toString
      name.takeWhile(_ != '_').stripPrefix("V").toIntOption.map(version => (version, owner, name))
    }
    val duplicateVersions = versions.groupBy(_._1).collect {
      case (version, copies) if copies.size > 1 =>
        s"[E-MIG] V$version exists ${copies.size} times across the build: ${copies.map { case (_, owner, name) => s"$owner/$name" }.sorted.mkString(", ")}"
    }
    val missingPins = pins.keys.toSeq.sorted
      .filterNot(byName.contains)
      .map(name => s"[E-MIG] $name is an applied migration and must remain in $pinnedHome")
    val newVersions = versions.map(_._1).filter(_ >= firstNew).distinct.sorted
    val gaps = newVersions.zipWithIndex.collect {
      case (version, index) if version != firstNew + index =>
        s"[E-MIG] V$version: new migrations must be consecutive from V$firstNew; expected V${firstNew + index}"
    }
    val each = found.flatMap { case (owner, file) =>
      val name = file.getFileName.toString
      pins.get(name) match {
        case Some(pinned) =>
          val actual = sha256(file)
          Seq(
            Option.when(actual != pinned)(
              s"[E-MIG] $name is an applied migration and must stay byte-identical (sha256 $pinned, found $actual)"
            ),
            Option.when(owner != pinnedHome)(s"[E-MIG] $name belongs to $pinnedHome, found in $owner")
          ).flatten
        case None =>
          name match {
            case newName(version, area) =>
              val part = Architecture.part(owner)
              val ownerArea = part.area.replace("util.", "")
              Seq(
                Option.when(part.kind != PartKind.Infra)(
                  s"[E-MIG] $name lives in $owner: a migration belongs to its owning infra part"
                ),
                Option.when(version.toInt < firstNew)(
                  s"[E-MIG] $name: a new migration is numbered from V$firstNew (rewrite/enforcement.md §5.4)"
                ),
                Option.when(area != ownerArea)(
                  s"[E-MIG] $name names area $area but lives in $owner (area $ownerArea): a migration names its owner"
                )
              ).flatten
            case _ =>
              Seq(s"[E-MIG] $name: a new migration is named V<n>__<area>_<what>.sql")
          }
      }
    }
    duplicateNames.toSeq ++ duplicateVersions.toSeq ++ missingPins ++ gaps ++ each
  }
}
