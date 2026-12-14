package com.histmersion
package util.data.maintenance

import kernel.Newtype
import util.process.{Argument, ExitCode, Processes, Ran, Tool}
import util.storage.{Content, Files, Key, Location, Root}

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

final class RelocationContractSuite extends FunSuite:
  private object Prefix extends Newtype[String, Pure]:
    def read(content: Content): T = carry(content.text)

  private def signer: Tool = Tool("codesign")
  private def old: Content = Content.utf8("old-prefix")
  private def marker: Key = Key(".prefix")
  private def binary: Content = Content.from(
    Vector(0xcf, 0xfa, 0xed, 0xfe, 0).map(_.toByte) ++ old.toBytes.toVector ++
      Content.utf8("/bin/tool").toBytes.toVector ++ Vector.fill(1024)(0.toByte) ++ Vector(7.toByte)
  )

  private def within(mounted: Boolean)(work: Files^ -> Unit): Unit =
    if mounted then
      Files.temporary(Location.Install)(work(summon[Files])).fold(problems => fail(problems.toString), identity)
    else work(Files.inMemory(Location.Install))

  Vector(false, true).foreach { mounted =>
    test(s"mounted=$mounted: text and NUL-padded paths relocate without changing adjacent bytes"):
      within(mounted) { files =>
        assert(files.write(marker, old).isRight)
        assert(files.write(Key("text"), Content.utf8("old-prefix/bin/tool\nold-prefix/lib")).isRight)
        assert(files.write(Key("binary"), binary).isRight)
        val processes = Processes.scripted((_, _) => fail("portable relocation invoked a signer"))
        val relocation = StoredRelocation(files, processes, signer, Relocation.Mode.Portable)
        assertEquals(
          relocation.relocate(),
          Right(Some(Relocation.Report(Relocation.Files(2), Relocation.Signed(0), Relocation.TooLong(0))))
        )
        val recorded = files.read(marker).fold(problems => fail(problems.toString), identity)
        val relocatedPrefix = recorded.text
        assertEquals(Root.lift.carried(Prefix.read(recorded)), files.path(Key.Root))
        assertEquals(files.read(Key("text")).map(_.text), Right(s"$relocatedPrefix/bin/tool\n$relocatedPrefix/lib"))
        val output = files.read(Key("binary")).fold(problems => fail(problems.toString), identity)
        assertEquals(output.size, binary.size)
        assertEquals(output.toBytes.last, 7.toByte)
        assert(output.text.contains(relocatedPrefix))
        assert(!output.text.contains(old.text))
        assertEquals(relocation.relocate(), Right(None))
      }

    test(s"mounted=$mounted: insufficient binary capacity is reported and bytes are preserved"):
      within(mounted) { files =>
        assert(files.write(marker, Content.utf8("x")).isRight)
        val input = Content.from(Vector[Byte](1, 0, 'x'.toByte, 0, 7))
        assert(files.write(Key("binary"), input).isRight)
        val relocation = StoredRelocation(
          files,
          Processes.scripted((_, _) => fail("unexpected signer")),
          signer,
          Relocation.Mode.Portable
        )
        assertEquals(
          relocation.relocate(),
          Right(Some(Relocation.Report(Relocation.Files(1), Relocation.Signed(0), Relocation.TooLong(1))))
        )
        assert(files.read(Key("binary")).exists(_.sameAs(input)))
      }

    test(s"mounted=$mounted: a signing failure keeps the marker and retries the changed Mach-O file"):
      within(mounted) { files =>
        assert(files.write(marker, old).isRight)
        assert(files.write(Key("binary"), binary).isRight)
        val calls = AtomicInteger(0)
        val expected = Argument.lift.carried(files.path(Key("binary")))
        val invoked = AtomicReference(Vector.empty[(Tool, Vector[Argument])])
        val processes = Processes.scripted { (tool, arguments) =>
          val _ = invoked.updateAndGet(_ :+ (tool, arguments))
          Right(Ran(if calls.incrementAndGet() == 1 then ExitCode(1) else ExitCode.Success, Content.utf8("fixture")))
        }
        val relocation = StoredRelocation(files, processes, signer, Relocation.Mode.MacOs)
        assertEquals(
          relocation.relocate().left.toOption.map(_.head),
          Some(Relocation.Refused.SigningFailed(ExitCode(1)))
        )
        assert(files.read(marker).exists(_.sameAs(old)))
        assertEquals(
          relocation.relocate(),
          Right(Some(Relocation.Report(Relocation.Files(0), Relocation.Signed(1), Relocation.TooLong(0))))
        )
        assertEquals(calls.get(), 2)
        assertEquals(
          invoked.get(),
          Vector.fill(2)((signer, Vector(Argument("--force"), Argument("--sign"), Argument("-"), expected)))
        )
        assertEquals(relocation.relocate(), Right(None))
      }

    test(s"mounted=$mounted: missing and malformed markers have explicit outcomes"):
      within(mounted) { files =>
        val relocation = StoredRelocation(
          files,
          Processes.scripted((_, _) => fail("unexpected signer")),
          signer,
          Relocation.Mode.Portable
        )
        assertEquals(relocation.relocate(), Right(None))
        assert(files.write(marker, Content.utf8("invalid\u0000prefix")).isRight)
        assertEquals(relocation.relocate().left.toOption.map(_.head), Some(Relocation.Refused.InvalidMarker))
      }
  }
