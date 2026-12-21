package com.histmersion
package cli

import cli.kernel.Exit
import util.console.Console
import util.storage.{Files, Key, Location}

import munit.FunSuite

final class NativeCheckSuite extends FunSuite:
  test("CLI self-check reads its real settings and wire without a server"):
    val reference = Files.resource(Location.Install, getClass.getClassLoader, Key("reference.conf")).toOption.get.text
    val messages = Vector.newBuilder[String]
    given Console = new Console:
      def line(text: String): Unit = messages += text
      def problem(text: String): Unit = fail(text)
    assertEquals(NativeCheck.run(reference), Exit.Done)
    assert(messages.result().exists(_.contains("JDK tzdb")))

  test("CLI self-check refuses malformed configuration"):
    given Console = new Console:
      def line(text: String): Unit = fail(text)
      def problem(text: String): Unit = ()
    assertEquals(NativeCheck.run("histmersion { broken = ["), Exit.Fault)
