package com.histmersion.util.storage.canary

object Bytes:
  def frozen(bytes: Array[Byte]): IArray[Byte] = IArray.unsafeFromArray(bytes)
