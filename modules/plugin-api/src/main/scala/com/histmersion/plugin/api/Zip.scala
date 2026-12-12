package com.histmersion
package plugin.api

import java.io.{ByteArrayInputStream, IOException}
import java.util.zip.ZipInputStream

import scala.caps.assumeSafe
import scala.language.experimental.captureChecking

@assumeSafe
object Zip:
  def first(bytes: IArray[Byte]): Either[Plugin.Failure, IArray[Byte]] =
    val input = ZipInputStream(ByteArrayInputStream(bytes.iterator.toArray))
    try
      var entry = Option(input.getNextEntry)
      while entry.exists(e => e.isDirectory || e.getName.startsWith("__MACOSX")) do entry = Option(input.getNextEntry)
      entry
        .toRight(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))
        .map(_ => IArray.from(input.readAllBytes()))
    catch case _: IOException => Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))
    finally input.close()
