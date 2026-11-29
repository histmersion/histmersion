package com.histmersion
package util.basemap

import io.github.iltotore.iron.constraint.any.Pure

final case class RemoteFile(size: RemoteFile.Size, etag: Option[RemoteFile.Etag])

object RemoteFile:
  type Size = Size.T
  object Size extends Newtype[Long, Pure]
  type Etag = Etag.T
  object Etag extends Newtype[String, Pure]
