package com.histmersion
package util.storage

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.nio.file.Path
import java.io.File

type Root = Root.T

object Root extends Newtype[String, Pure]:
  def searchPath(text: Option[String]): Vector[Root] =
    text.toVector.flatMap(_.split(File.pathSeparator).toVector).filter(_.nonEmpty).map(carry)

  extension (root: Root)
    private[storage] def text: String = unwrap(root)
    def specified: Option[Root] = Option.when(unwrap(root).trim.nonEmpty)(root)
    def orElse(fallback: Root): Root = if unwrap(root).trim.isEmpty then fallback else root
    def /(key: Key): Root = carry(Path.of(unwrap(root)).resolve(key.text).toString)
    def parent: Root = Option(Path.of(unwrap(root)).toAbsolutePath.getParent).fold(root)(path => carry(path.toString))
  private[storage] def of(text: String): Root = carry(text)
