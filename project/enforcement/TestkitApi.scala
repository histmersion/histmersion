package histmersion.enforcement

import java.io.{ByteArrayInputStream, DataInputStream, File}
import java.nio.file.Files
import sbt.*
import sbt.Keys.*
import scala.jdk.CollectionConverters.*

object TestkitApi {
  val ruleId: String = "E-TESTKITAPI"
  val testkitApiCheck = taskKey[Unit]("Check the plugin testkit's recorded public JVM API")
  val testkitApiUpdate = taskKey[Unit]("Deliberately record the plugin testkit's public JVM API")
  val testkitApiTest = taskKey[Unit]("Test the class-file API reader")

  final case class Surface(owner: String, enclosing: Option[String], visible: Boolean, lines: Vector[String])

  def surface(bytes: Array[Byte]): Surface = {
    val in = new DataInputStream(new ByteArrayInputStream(bytes))
    require(in.readInt() == 0xcafebabe, "not a class file")
    in.readUnsignedShort()
    in.readUnsignedShort()
    val count = in.readUnsignedShort()
    val utf8 = scala.collection.mutable.Map.empty[Int, String]
    val classes = scala.collection.mutable.Map.empty[Int, Int]
    val constants = scala.collection.mutable.Map.empty[Int, String]
    val strings = scala.collection.mutable.Map.empty[Int, Int]
    var index = 1
    while index < count do {
      in.readUnsignedByte() match {
        case 1                          => utf8(index) = in.readUTF()
        case 3                          => constants(index) = in.readInt().toString
        case 4                          => constants(index) = java.lang.Float.toHexString(in.readFloat())
        case 5                          => constants(index) = in.readLong().toString; index += 1
        case 6                          => constants(index) = java.lang.Double.toHexString(in.readDouble()); index += 1
        case 7                          => classes(index) = in.readUnsignedShort()
        case 8                          => strings(index) = in.readUnsignedShort()
        case 16 | 19 | 20               => in.readUnsignedShort()
        case 9 | 10 | 11 | 12 | 17 | 18 => in.readUnsignedShort(); in.readUnsignedShort()
        case 15                         => in.readUnsignedByte(); in.readUnsignedShort()
        case other                      => throw new IllegalArgumentException(s"unknown constant pool tag $other")
      }
      index += 1
    }
    def name(index: Int): String = if index == 0 then "-" else utf8(classes(index))
    def attributes(): Vector[(String, Array[Byte])] =
      Vector.fill(in.readUnsignedShort()) {
        val attribute = utf8(in.readUnsignedShort())
        val length = in.readInt()
        require(length >= 0, "attribute too large")
        val value = in.readNBytes(length)
        require(value.length == length, "truncated attribute")
        attribute -> value
      }
    def apiAttributes(all: Vector[(String, Array[Byte])]): String =
      all
        .flatMap { case (attribute, bytes) =>
          val value = new DataInputStream(new ByteArrayInputStream(bytes))
          attribute match {
            case "Signature"  => Some(s"signature=${utf8(value.readUnsignedShort())}")
            case "Exceptions" =>
              Some(
                Vector
                  .fill(value.readUnsignedShort())(name(value.readUnsignedShort()))
                  .sorted
                  .mkString("throws=", ",", "")
              )
            case "ConstantValue" =>
              val constant = value.readUnsignedShort()
              val text = strings
                .get(constant)
                .map(utf8)
                .getOrElse(
                  constants.getOrElse(constant, throw new IllegalArgumentException(s"invalid constant $constant"))
                )
              Some(s"constant=${text.flatMap(c => f"${c.toInt}%04x")}")
            case _ => None
          }
        }
        .sorted
        .mkString(" ")
    def visible(flags: Int): Boolean = (flags & 0x0005) != 0
    val flags = in.readUnsignedShort()
    val ownerIndex = in.readUnsignedShort()
    val owner = name(ownerIndex)
    val parent = name(in.readUnsignedShort())
    val interfaces = Vector.fill(in.readUnsignedShort())(name(in.readUnsignedShort())).sorted
    def members(kind: String): Vector[String] =
      Vector
        .fill(in.readUnsignedShort()) {
          val access = in.readUnsignedShort()
          val member = utf8(in.readUnsignedShort())
          val descriptor = utf8(in.readUnsignedShort())
          val attrs = apiAttributes(attributes())
          Option.when(visible(access))(s"$kind $owner $access $member $descriptor $attrs".trim)
        }
        .flatten
    val fields = members("field")
    val methods = members("method")
    val all = attributes()
    var enclosing = Option.empty[String]
    var nested = Option.empty[Int]
    var exposed = visible(flags)
    all.foreach { case (attribute, bytes) =>
      val value = new DataInputStream(new ByteArrayInputStream(bytes))
      if attribute == "EnclosingMethod" then exposed = false
      else if attribute == "InnerClasses" then {
        Vector.fill(value.readUnsignedShort()) {
          val inner = value.readUnsignedShort()
          val outer = value.readUnsignedShort()
          val simple = value.readUnsignedShort()
          val access = value.readUnsignedShort()
          if inner == ownerIndex then {
            exposed = visible(access) && simple != 0
            nested = Some(access)
            enclosing = Option.when(outer != 0)(name(outer))
          }
        }
      }
    }
    require(in.available() == 0, "trailing class-file bytes")
    val header =
      s"class $owner $flags extends $parent interfaces=${interfaces.mkString(",")} " +
        (nested.map(access => s"nested=$access").toVector :+ apiAttributes(all)).filter(_.nonEmpty).mkString(" ")
    Surface(owner, enclosing, exposed && !all.exists(_._1 == "EnclosingMethod"), header.trim +: (fields ++ methods))
  }

  def listing(directory: File): String = {
    require(directory.isDirectory, s"missing class directory: $directory")
    val paths = Files.walk(directory.toPath)
    val surfaces =
      try
        paths.iterator.asScala
          .filter(_.toString.endsWith(".class"))
          .map(path => surface(Files.readAllBytes(path)))
          .toVector
      finally paths.close()
    val owners = surfaces.map(s => s.owner -> s).toMap
    def public(s: Surface, seen: Set[String]): Boolean =
      s.visible && !seen.contains(s.owner) && s.enclosing.forall(parent =>
        owners.get(parent).exists(public(_, seen + s.owner))
      )
    val lines = surfaces.filter(public(_, Set.empty)).flatMap(_.lines).sorted
    require(lines.nonEmpty, "the plugin testkit has no public API")
    lines.mkString("", "\n", "\n")
  }

  def checked(record: File, actual: String): Unit = {
    val expected = if record.isFile then IO.read(record) else ""
    if expected != actual then {
      val before = expected.linesIterator.toSet
      val after = actual.linesIterator.toSet
      val diff = (before -- after).toVector.sorted.map("- " + _) ++ (after -- before).toVector.sorted.map("+ " + _)
      throw new MessageOnlyException(
        s"[$ruleId] the plugin testkit's public JVM API changed: ${record.getPath}\n" +
          diff.mkString("\n") +
          "\nReview the change, then run plugin-testkit/testkitApiUpdate to record it deliberately."
      )
    }
  }

  val settings: Seq[Setting[?]] = Seq(
    testkitApiTest := Def.uncached(TestkitApiChecks.run(target.value / "testkit-api-tests")),
    testkitApiCheck := Def.uncached {
      val _ = (Compile / compile).value
      checked(baseDirectory.value / "api" / "public-api.txt", listing((Compile / classDirectory).value))
    },
    Compile / compile := Def.uncached {
      val analysis = (Compile / compile).value
      val _ = testkitApiTest.value
      checked(baseDirectory.value / "api" / "public-api.txt", listing((Compile / classDirectory).value))
      analysis
    },
    testkitApiUpdate := Def.uncached {
      val _ = (Compile / compileIncremental).value
      IO.write(baseDirectory.value / "api" / "public-api.txt", listing((Compile / classDirectory).value))
    },
    testkitApiUpdate := testkitApiUpdate.dependsOn(Formatting.checked(Compile), testkitApiTest).value
  )
}
