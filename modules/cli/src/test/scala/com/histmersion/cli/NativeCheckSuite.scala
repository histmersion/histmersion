package com.histmersion
package cli

import cli.kernel.Exit
import util.console.Console
import util.storage.{Files, Key, Location}

import munit.FunSuite

final class NativeCheckSuite extends FunSuite:
  private val loader = getClass.getClassLoader

  private def reference: String =
    Files.resource(Location.Install, loader, Key("reference.conf")).toOption.get.text

  test("CLI self-check reads its real settings, plugin templates and wire without a server"):
    val messages = Vector.newBuilder[String]
    given Console = new Console:
      def line(text: String): Unit = messages += text
      def problem(text: String): Unit = fail(text)
    assertEquals(NativeCheck.run(reference, loader), Exit.Done)
    assert(messages.result().exists(text => text.contains("JDK tzdb") && text.contains("plugin templates")))

  test("CLI self-check refuses malformed configuration"):
    given Console = new Console:
      def line(text: String): Unit = fail(text)
      def problem(text: String): Unit = ()
    assertEquals(NativeCheck.run("histmersion { broken = [", loader), Exit.Fault)

  test("CLI self-check refuses a binary without its plugin templates"):
    val problems = Vector.newBuilder[String]
    given Console = new Console:
      def line(text: String): Unit = fail(text)
      def problem(text: String): Unit = problems += text
    val bare = new ClassLoader(null) {}
    assertEquals(NativeCheck.run(reference, bare), Exit.Fault)
    assert(problems.result().exists(_.contains("plugin templates")))
