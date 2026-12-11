package histmersion.enforcement

import java.io.{DataInputStream, File}
import java.nio.file.Files

object StyleUses {
  final case class Use(vocabulary: String, caseName: String)

  private val vocabularies: Seq[String] = Seq("Class", "Token")

  private val generatedDirectories: Seq[String] =
    Seq(Stylesheet.generatedPackage, Stylesheet.wirePackage).map(_.replace('.', '/') + "/")

  private val generatedOwners: Map[String, String] =
    (for {
      generatedDirectory <- generatedDirectories
      vocabulary <- vocabularies
      owner <- Seq(vocabulary, s"$vocabulary$$")
    } yield s"$generatedDirectory$owner" -> vocabulary).toMap

  private def generatedFile(relative: String): Boolean =
    generatedDirectories.exists(directory =>
      relative.startsWith(directory) &&
        vocabularies.exists(vocabulary => relative.stripPrefix(directory).startsWith(vocabulary))
    )

  def referenced(classDirectories: Seq[File]): Set[Use] =
    classDirectories
      .filter(_.isDirectory)
      .flatMap { directory =>
        val root = directory.toPath
        val files = Files.walk(root)
        try
          files
            .filter(path => path.toString.endsWith(".class"))
            .toArray
            .toSeq
            .map(_.asInstanceOf[java.nio.file.Path])
            .filterNot(path => generatedFile(root.relativize(path).toString.replace(File.separatorChar, '/')))
            .flatMap(path => members(Files.readAllBytes(path)))
        finally files.close()
      }
      .toSet

  def members(bytes: Array[Byte]): Seq[Use] = {
    val in = new DataInputStream(new java.io.ByteArrayInputStream(bytes))
    if in.readInt() != 0xcafebabe then Seq.empty
    else {
      in.readUnsignedShort()
      in.readUnsignedShort()
      val count = in.readUnsignedShort()
      val utf8 = scala.collection.mutable.Map.empty[Int, String]
      val classNames = scala.collection.mutable.Map.empty[Int, Int]
      val nameAndTypes = scala.collection.mutable.Map.empty[Int, Int]
      val refs = scala.collection.mutable.ListBuffer.empty[(Int, Int)]
      var index = 1
      while index < count do {
        val tag = in.readUnsignedByte()
        tag match {
          case 1                => utf8(index) = in.readUTF()
          case 3 | 4            => in.readInt()
          case 5 | 6            => in.readLong(); index += 1
          case 7                => classNames(index) = in.readUnsignedShort()
          case 8 | 16 | 19 | 20 => in.readUnsignedShort()
          case 9 | 10 | 11      => refs += (in.readUnsignedShort() -> in.readUnsignedShort())
          case 12               => nameAndTypes(index) = in.readUnsignedShort(); in.readUnsignedShort()
          case 15               => in.readUnsignedByte(); in.readUnsignedShort()
          case 17 | 18          => in.readUnsignedShort(); in.readUnsignedShort()
          case other            => throw new IllegalStateException(s"constant pool tag $other is not known")
        }
        index += 1
      }
      refs.toList.flatMap { case (classIndex, nameAndType) =>
        for {
          owner <- classNames.get(classIndex).flatMap(utf8.get)
          vocabulary <- generatedOwners.get(owner)
          name <- nameAndTypes.get(nameAndType).flatMap(utf8.get)
        } yield Use(vocabulary, name)
      }
    }
  }
}
