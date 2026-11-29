package com.histmersion
package util.storage

import com.histmersion.{ByteCount, ByteOffset}
import com.histmersion.util.basemap.PmTiles

trait RandomReader extends AutoCloseable:
  def where: Blob.Location
  def size: ByteCount

  def read(offset: ByteOffset, length: PmTiles.ByteLength): ByteSource.Content

  def readUpTo(offset: ByteOffset, length: PmTiles.ByteLength): ByteSource.Content
