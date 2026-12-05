package com.histmersion.util.plugins.guard

import com.histmersion.plugin.api.{Credential, Files, Plugin, Settings}
import com.histmersion.util.http.Url
import com.histmersion.util.plugins.Grants
import munit.FunSuite

final class GrantedFilesSuite extends FunSuite:
  private val grants =
    Grants(Vector.empty[Url.Host], Vector(Files.Root("library-path"), Files.Root("unset")), Vector.empty, Vector.empty)

  test("a granted root reads, writes and lists below its directory"):
    val files = GrantedFiles(grants, GrantedFilesSuite.Folder("target/granted-files/written"))
    val root = Files.Root("library-path")
    assertEquals(files.write(root, Files.Path("books/one.txt"), Files.Content.of(IArray[Byte](104, 105))), Right(()))
    assertEquals(files.read(root, Files.Path("books/one.txt")).map(_.plain.toVector), Right(Vector[Byte](104, 105)))
    assertEquals(files.list(root, Files.Path("books")), Right(Vector(Files.Path("books/one.txt"))))
    assertEquals(files.read(root, Files.Path("books/two.txt")), Left(Plugin.Failure.NotFound))
    assertEquals(files.read(root, Files.Path("books")), Left(Plugin.Failure.Invalid(Plugin.Failure.Field("path"))))

  test("a path that climbs out, a root the manifest does not name, an unset root are refused"):
    val files = GrantedFiles(grants, GrantedFilesSuite.Folder("target/granted-files/refused"))
    val root = Files.Root("library-path")
    assertEquals(
      files.read(root, Files.Path("../etc/passwd")),
      Left(Plugin.Failure.Invalid(Plugin.Failure.Field("path")))
    )
    assertEquals(
      files.read(root, Files.Path("/etc/passwd")),
      Left(Plugin.Failure.Invalid(Plugin.Failure.Field("path")))
    )
    assertEquals(
      files.read(Files.Root("home"), Files.Path("x")),
      Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
    )
    assertEquals(
      files.read(Files.Root("unset"), Files.Path("x")),
      Left(Plugin.Failure.Invalid(Plugin.Failure.Field("unset")))
    )

object GrantedFilesSuite:
  final class Folder(directory: String) extends Settings:
    def text(key: Settings.Key): Either[Plugin.Failure, Option[Settings.Text]] =
      Right(Option.when(key == Settings.Key("library-path"))(Settings.Text.of(directory)))
    def texts(key: Settings.Key): Either[Plugin.Failure, Vector[Settings.Text]] = Right(Vector.empty)
    def number(key: Settings.Key): Either[Plugin.Failure, Option[Settings.Number]] = Right(None)
    def flag(key: Settings.Key): Either[Plugin.Failure, Option[Settings.Flag]] = Right(None)
    def credential(key: Settings.Key): Either[Plugin.Failure, Option[Credential]] = Right(None)
