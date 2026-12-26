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
    val most = (bytes.length.toLong * expansion).min(Int.MaxValue - 8L).toInt
    try
      var entry = Option(input.getNextEntry)
      while entry.exists(e => e.isDirectory || e.getName.startsWith("__MACOSX")) do entry = Option(input.getNextEntry)
      entry
        .toRight(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))
        .flatMap { _ =>
          val read = input.readNBytes(most + 1)
          if read.length > most then Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))
          else Right(IArray.from(read))
        }
    catch case _: IOException => Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))
    finally input.close()

  private def expansion: Long = 100L
