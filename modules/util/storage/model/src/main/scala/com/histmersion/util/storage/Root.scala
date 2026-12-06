package com.histmersion.util.storage

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import java.nio.file.Path

type Root = Root.T

object Root extends Newtype[String, Pure]:
  extension (root: Root)
    private[storage] def text: String = unwrap(root)
    def orElse(fallback: Root): Root = if unwrap(root).trim.isEmpty then fallback else root
    def /(key: Key): Root = carry(Path.of(unwrap(root)).resolve(key.text).toString)
    def parent: Root = Option(Path.of(unwrap(root)).toAbsolutePath.getParent).fold(root)(path => carry(path.toString))
  private[storage] def of(text: String): Root = carry(text)
