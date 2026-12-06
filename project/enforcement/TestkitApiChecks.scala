package histmersion.enforcement

import java.io.{ByteArrayOutputStream, DataOutputStream}
import java.nio.file.Files
import sbt.*

object TestkitApiChecks {
  private def fixture(
      owner: String = "api/Example",
      access: Int = 0x21,
      memberAccess: Int = 1,
      descriptor: String = "()Ljava/util/List;",
      signature: String = "()Ljava/util/List<Ljava/lang/String;>;",
      parent: String = "java/lang/Object",
      code: Int = 0,
      thrown: String = "java/io/IOException",
      method: String = "read",
      local: Boolean = false,
      fieldAccess: Int = 0x19,
      fieldName: String = "answer",
      fieldType: String = "J",
      constant: Long = 42L,
      contract: Option[String] = None,
      innerAccess: Option[Int] = None,
      outer: String = "api/Outer"
  ): Array[Byte] = {
    val bytes = new ByteArrayOutputStream()
    val out = new DataOutputStream(bytes)
    out.writeInt(0xcafebabe)
    out.writeShort(0)
    out.writeShort(65)
    out.writeShort(31)
    def text(value: String): Unit = { out.writeByte(1); out.writeUTF(value) }
    def cls(index: Int): Unit = { out.writeByte(7); out.writeShort(index) }
    text(owner)
    cls(1)
    text(parent)
    cls(3)
    text(method)
    text(descriptor)
    text("Signature")
    text(signature)
    text("Code")
    text("InnerClasses")
    text(outer)
    cls(11)
    text("Nested")
    text("Exceptions")
    text(thrown)
    cls(15)
    text("EnclosingMethod")
    text(fieldName)
    text(fieldType)
    text("ConstantValue")
    out.writeByte(5)
    out.writeLong(constant)
    text(constant.toString)
    out.writeByte(8)
    out.writeShort(23)
    out.writeByte(6)
    out.writeDouble(constant.toDouble)
    out.writeByte(3)
    out.writeInt(constant.toInt)
    out.writeByte(4)
    out.writeFloat(constant.toFloat)
    text(contract.getOrElse("api/Contract"))
    cls(29)
    Seq(access, 2, 4, contract.size).foreach(out.writeShort)
    contract.foreach(_ => out.writeShort(30))
    Seq(1, fieldAccess, 18, 19, 1, 20).foreach(out.writeShort)
    out.writeInt(2)
    val constantIndex = fieldType match {
      case "J"                  => 21
      case "Ljava/lang/String;" => 24
      case "D"                  => 25
      case "I"                  => 27
      case "F"                  => 28
      case other                => throw new IllegalArgumentException(s"unsupported constant descriptor $other")
    }
    Seq(constantIndex, 1, memberAccess, 5, 6, 3).foreach(out.writeShort)
    out.writeShort(7)
    out.writeInt(2)
    out.writeShort(8)
    out.writeShort(9)
    out.writeInt(15)
    out.writeShort(1)
    out.writeShort(1)
    out.writeInt(3)
    out.writeByte(if code == 0 then 0 else 1)
    out.writeByte(if code == 0 then 1 else 0)
    out.writeByte(176)
    out.writeShort(0)
    out.writeShort(0)
    out.writeShort(14)
    out.writeInt(4)
    out.writeShort(1)
    out.writeShort(16)
    out.writeShort(innerAccess.size + (if local then 1 else 0))
    innerAccess.foreach { flags =>
      out.writeShort(10)
      out.writeInt(10)
      Seq(1, 2, 12, 13, flags).foreach(out.writeShort)
    }
    if local then {
      out.writeShort(17)
      out.writeInt(4)
      out.writeShort(12)
      out.writeShort(0)
    }
    out.flush()
    bytes.toByteArray
  }

  def run(directory: File): Unit = {
    IO.createDirectory(directory)
    val root = Files.createTempDirectory(directory.toPath, "reader-")
    val ordinary = TestkitApi.surface(fixture())
    require(ordinary.visible, "public classes must be listed")
    require(ordinary.lines.exists(_.contains("signature=()Ljava/util/List<Ljava/lang/String;>;")))
    require(ordinary.lines.exists(_.contains("throws=java/io/IOException")))
    require(ordinary == TestkitApi.surface(fixture(code = 1)), "method bodies must not affect the API")
    require(ordinary != TestkitApi.surface(fixture(descriptor = "()Ljava/lang/String;")))
    require(ordinary != TestkitApi.surface(fixture(signature = "()Ljava/util/List<Ljava/lang/Integer;>;")))
    require(ordinary != TestkitApi.surface(fixture(parent = "api/Parent")))
    require(ordinary != TestkitApi.surface(fixture(memberAccess = 0x11)))
    require(ordinary != TestkitApi.surface(fixture(thrown = "java/lang/Exception")))
    require(ordinary != TestkitApi.surface(fixture(method = "readAgain")))
    require(ordinary != TestkitApi.surface(fixture(contract = Some("api/Contract"))))
    require(ordinary != TestkitApi.surface(fixture(fieldAccess = 0x09)))
    require(ordinary != TestkitApi.surface(fixture(fieldName = "renamed")))
    Seq("J", "Ljava/lang/String;", "D", "I", "F").foreach { fieldType =>
      val first = TestkitApi.surface(fixture(fieldType = fieldType))
      require(first.lines.exists(line => line.startsWith("field ") && line.contains("constant=")))
      require(first != TestkitApi.surface(fixture(fieldType = fieldType, constant = 43L)))
    }
    require(!TestkitApi.surface(fixture(fieldAccess = 2)).lines.exists(_.startsWith("field ")))
    require(
      TestkitApi
        .surface(fixture(method = "<init>", descriptor = "()V", signature = "()V"))
        .lines
        .exists(_.contains("<init> ()V"))
    )
    require(TestkitApi.surface(fixture(memberAccess = 4)).lines.exists(_.startsWith("method ")))
    require(!TestkitApi.surface(fixture(memberAccess = 2)).lines.exists(_.startsWith("method ")))
    require(!TestkitApi.surface(fixture(access = 0x20)).visible)
    require(!TestkitApi.surface(fixture(innerAccess = Some(2))).visible)
    require(TestkitApi.surface(fixture(innerAccess = Some(1))).enclosing.contains("api/Outer"))
    require(TestkitApi.surface(fixture(innerAccess = Some(1))) != TestkitApi.surface(fixture(innerAccess = Some(4))))
    require(!TestkitApi.surface(fixture(local = true, innerAccess = Some(1))).visible)
    def write(name: String, bytes: Array[Byte]): Unit = { Files.write(root.resolve(name), bytes); () }
    write("Outer.class", fixture(owner = "api/Outer", access = 0x20))
    write("Hidden.class", fixture(owner = "api/Outer$Nested", innerAccess = Some(1)))
    write("Example.class", fixture())
    val listed = TestkitApi.listing(root.toFile)
    require(!listed.contains("api/Outer"), "a hidden outer class hides its public nested classes")
    val record = root.resolve("public-api.txt").toFile
    IO.write(record, listed)
    TestkitApi.checked(record, listed)
    def refused(actual: String): Boolean =
      try { TestkitApi.checked(record, actual); false }
      catch { case failure: MessageOnlyException => failure.getMessage.contains(TestkitApi.ruleId) }
    require(refused(listed + "method added\n"), "an addition must fail until recorded")
    require(refused(""), "a removal must fail until recorded")
    IO.write(record, "")
    require(refused(listed), "an empty record must fail")
    try {
      TestkitApi.checked(root.resolve("missing.txt").toFile, listed)
      sys.error("a missing record must fail")
    } catch { case failure: MessageOnlyException => require(failure.getMessage.contains(TestkitApi.ruleId)) }
  }
}
