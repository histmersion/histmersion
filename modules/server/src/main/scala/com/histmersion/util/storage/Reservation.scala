package com.histmersion
package util.storage

import com.histmersion.{ByteCount, ByteOffset}

import java.io.OutputStream

trait Reservation extends AutoCloseable:
  def key: Store.Key

  def where: Blob.Location

  def output(): OutputStream

  def writeAt(offset: ByteOffset, bytes: ByteSource.Content): Unit

  def size: ByteCount

  def commit(
      keepPermissions: Store.KeepPermissions = Store.KeepPermissions.DefaultPermissions
  ): Either[Store.Error, Stored]

  def discard(): Unit

  def close(): Unit

  private[util] def onDisk: Either[Store.Error, java.nio.file.Path]
