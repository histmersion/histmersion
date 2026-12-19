package com.histmersion
package util.plugins.guard

import domain.kernel.entity.IdSource
import plugin.api.{Credential, Files, Plugin, Settings, Text}
import util.http.Url
import util.plugins.Grants
import util.storage.{Files as Storage, Key, Location, Root, StorageProblem}

import munit.FunSuite

import java.time.Instant

final class GrantedFilesSuite extends FunSuite:
  private val names = IdSource.counting(Instant.EPOCH)
  private val grants =
    Grants(Vector.empty[Url.Host], Vector(Files.Root("library-path"), Files.Root("unset")), Vector.empty, Vector.empty)

  test("a granted root reads, writes and lists below its directory"):
    assert(Storage.mount(Location.PluginRoot, Root("target/granted-files/written")).isRight)
    val files = GrantedFiles(grants, GrantedFilesSuite.Folder("target/granted-files/written"), names)
    val root = Files.Root("library-path")
    assertEquals(files.write(root, Files.Path("books/one.txt"), Files.Content.of(Text.utf8Bytes("hi"))), Right(()))
    assertEquals(files.read(root, Files.Path("books/one.txt")).map(_.plain.toVector), Right(Vector[Byte](104, 105)))
    assertEquals(files.list(root, Files.Path("books")), Right(Vector(Files.Path("books/one.txt"))))
    assertEquals(files.read(root, Files.Path("books/two.txt")), Left(Plugin.Failure.NotFound))
    assertEquals(files.read(root, Files.Path("books")), Left(Plugin.Failure.Invalid(Plugin.Failure.Field("path"))))

  test("staged inputs stay under a granted root and are removed after success, failure and exception"):
    val directory = "target/granted-files/staged"
    val storage = Storage
      .mount(Location.PluginRoot, Root("target/granted-files/staged"))
      .fold(problems => fail(problems.toString), identity)
    val files = GrantedFiles(grants, GrantedFilesSuite.Folder(directory), names)
    val root = Files.Root("library-path")
    val bytes = Files.Content.of(Text.utf8Bytes("\u0001\u0002"))
    def staged(refuse: Boolean): Either[Plugin.Failure, Unit] =
      files.staged(root, Files.Path("input.pdf"), bytes) { path =>
        assert(path.plain.startsWith(directory + "/.histmersion-"))
        val key = Key.lift
          .parsed(Files.Path.of(path.plain.stripPrefix(directory + "/")))
          .fold(problem => fail(problem.toString), identity)
        assertEquals(storage.read(key).map(_.toBytes.toVector), Right(Vector[Byte](1, 2)))
        if refuse then Left(Plugin.Failure.Unreachable) else Right(())
      }
    assertEquals(staged(refuse = false), Right(()))
    assertEquals(staged(refuse = true), Left(Plugin.Failure.Unreachable))
    val _ = intercept[IllegalStateException] {
      val _ = files.staged(root, Files.Path("input.pdf"), bytes)(_ => throw IllegalStateException("crafted"))
    }
    assertEquals(files.list(root, Files.Path("")), Right(Vector.empty))
    Vector("../input.pdf", "/input.pdf", "dir/input.pdf", "").foreach { name =>
      assertEquals(
        files.staged(root, Files.Path.of(name), bytes)(_ => Right(())),
        Left(Plugin.Failure.Invalid(Plugin.Failure.Field("path")))
      )
    }
    assertEquals(
      files.staged(Files.Root("home"), Files.Path("input.pdf"), bytes)(_ => Right(())),
      Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
    )

  test("a root whose directory is missing is refused naming its setting, and no directory is made"):
    val missing = Root("target/granted-files/never-made")
    val files = GrantedFiles(grants, GrantedFilesSuite.Folder("target/granted-files/never-made"), names)
    val root = Files.Root("library-path")
    val refused = Left(Plugin.Failure.Invalid(Plugin.Failure.Field("library-path")))
    assertEquals(files.write(root, Files.Path("one.txt"), Files.Content.of(Text.utf8Bytes("hi"))), refused)
    assertEquals(files.list(root, Files.Path("books")), refused)
    assertEquals(
      Storage.existing(Location.PluginRoot, missing).left.map(_.head),
      Left(StorageProblem.Absent(Location.PluginRoot, missing))
    )

  test("a path that climbs out, a root the manifest does not name, an unset root are refused"):
    assert(Storage.mount(Location.PluginRoot, Root("target/granted-files/refused")).isRight)
    val files = GrantedFiles(grants, GrantedFilesSuite.Folder("target/granted-files/refused"), names)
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
    def entries(key: Settings.Key): Either[Plugin.Failure, Vector[(Settings.Key, Option[Settings.Text])]] =
      Right(Vector.empty)
