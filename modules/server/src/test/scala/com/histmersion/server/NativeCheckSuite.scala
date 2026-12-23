package com.histmersion
package server

import util.storage.{Files, Key, Location}

import hearth.kindlings.optics.syntax.*
import io.netty.buffer.{PooledByteBufAllocator, UnpooledByteBufAllocator}
import munit.FunSuite

final class NativeCheckSuite extends FunSuite:
  test("server self-check validates its real bundled resources without opening a database"):
    val bundled = Serving.Bundled.read(getClass.getClassLoader)
    assertEquals(
      Serving.selfCheck(bundled, UnpooledByteBufAllocator.DEFAULT, TestComposition.clock),
      ServerExit.Stopped
    )
    assertEquals(
      Serving.netty.eventLoopConfig.serverChannel.getName,
      "io.netty.channel.socket.nio.NioServerSocketChannel"
    )

  test("pooled transport and a missing build id refuse the self-check"):
    val bundled = Serving.Bundled.read(getClass.getClassLoader)
    assertEquals(Serving.selfCheck(bundled, PooledByteBufAllocator.DEFAULT, TestComposition.clock), ServerExit.Failed)
    assertEquals(
      Serving.selfCheck(bundled.modify(_.built).setTo(None), UnpooledByteBufAllocator.DEFAULT, TestComposition.clock),
      ServerExit.Failed
    )

  test("missing linked assets or a migration refuse the self-check"):
    val bundled = Serving.Bundled.read(getClass.getClassLoader)
    val migration = Files
      .resource(Location.Install, bundled.loader, Key("db/migration/index.txt"))
      .toOption
      .get
      .text
      .linesIterator
      .next()
    Vector("web/main.js", "web/style.css", "db/migration/index.txt", s"db/migration/$migration").foreach { missing =>
      val loader = new ClassLoader(bundled.loader):
        override def getResourceAsStream(name: String): java.io.InputStream | Null =
          if name == missing then null else super.getResourceAsStream(name)
      assertEquals(
        Serving
          .selfCheck(bundled.modify(_.loader).setTo(loader), UnpooledByteBufAllocator.DEFAULT, TestComposition.clock),
        ServerExit.Failed
      )
    }

  test("an empty linked asset refuses the self-check"):
    val bundled = Serving.Bundled.read(getClass.getClassLoader)
    val loader = new ClassLoader(bundled.loader):
      override def getResourceAsStream(name: String): java.io.InputStream | Null =
        if name == "web/main.js" then java.io.ByteArrayInputStream(Array.emptyByteArray)
        else super.getResourceAsStream(name)
    assertEquals(
      Serving
        .selfCheck(bundled.modify(_.loader).setTo(loader), UnpooledByteBufAllocator.DEFAULT, TestComposition.clock),
      ServerExit.Failed
    )

  test("missing reference.conf refuses resource loading explicitly"):
    val loader = new ClassLoader(null) {}
    val refused = intercept[IllegalStateException](Serving.Bundled.read(loader))
    assert(refused.getMessage.contains("reference.conf"))
