package com.histmersion
package cli

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.string.Match

import java.nio.file.Path

type PluginRepository = PluginRepository.T

object PluginRepository extends Newtype[String, Match["(https?|file):.+"]]:

  def parse(raw: String, isDirectory: Path => Boolean): Either[String, PluginRepository] =
    val trimmed = raw.trim
    option(trimmed) match
      case Some(url) => Right(url)
      case None      =>
        val dir = Path.of(trimmed).toAbsolutePath.normalize
        if isDirectory(dir) then either(dir.toUri.toString) else Left(s"no such directory: $dir")
