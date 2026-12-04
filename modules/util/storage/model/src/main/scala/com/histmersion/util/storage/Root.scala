package com.histmersion.util.storage

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type Root = Root.T

object Root extends Newtype[String, Pure]:
  extension (root: Root) private[storage] def text: String = unwrap(root)
  private[storage] def of(text: String): Root = carry(text)
