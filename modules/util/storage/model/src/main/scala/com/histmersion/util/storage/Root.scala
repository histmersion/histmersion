package com.histmersion
package util.storage

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.io.File
import java.net.URI
import java.nio.file.Path

type Root = Root.T

object Root extends Newtype[String, Pure]:
  enum Placement derives CanEqual:
    case Inside, Apart

  def searchPath(text: Option[String]): Vector[Root] =
    text.toVector.flatMap(_.split(File.pathSeparator).toVector).filter(_.nonEmpty).map(carry)

  def fromFile(file: File): Root = carry(file.getPath)

  extension (root: Root)
    private[storage] def text: String = unwrap(root)
    def specified: Option[Root] = Option.when(unwrap(root).trim.nonEmpty)(root)
    def orElse(fallback: Root): Root = if unwrap(root).trim.isEmpty then fallback else root
    def expandedAt(home: Root): Root =
      val raw = unwrap(root)
      if raw == "~" then home
      else if raw.startsWith("~/") then Key.parsed(raw.drop(2)).toOption.fold(home)(below => home / below)
      else root
    def /(key: Key): Root = carry(Path.of(unwrap(root)).resolve(key.text).toString)
    def placing(inner: Root): Placement =
      if Path.of(unwrap(inner)).toAbsolutePath.normalize.startsWith(Path.of(unwrap(root)).toAbsolutePath.normalize)
      then Placement.Inside
      else Placement.Apart
    def parent: Root = Option(Path.of(unwrap(root)).toAbsolutePath.getParent).fold(root)(path => carry(path.toString))
    def uri: URI = Path.of(unwrap(root)).toUri
    def fileName: Option[Key] =
      Option(Path.of(unwrap(root)).getFileName).flatMap(name => Key.parsed(name.toString).toOption)
    def confined(asked: Root): Option[Key] =
      Option
        .when(!unwrap(asked).contains('\u0000') && !unwrap(root).contains('\u0000')) {
          val base = Path.of(unwrap(root)).toAbsolutePath.normalize
          val target = base.resolve(unwrap(asked).trim).normalize
          Option.when(target.startsWith(base)) {
            val below = base.relativize(target)
            Vector.range(0, below.getNameCount).map(below.getName(_).toString).filter(_.nonEmpty).mkString("/")
          }
        }
        .flatten
        .flatMap(text => Key.parsed(text).toOption)
  private[storage] def of(text: String): Root = carry(text)
