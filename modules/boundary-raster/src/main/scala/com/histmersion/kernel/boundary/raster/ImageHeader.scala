package com.histmersion
package kernel.boundary.raster

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec

final case class ImageHeader(width: ImageHeader.Width, height: ImageHeader.Height)

object ImageHeader:
  type Width = Width.T
  object Width extends Newtype[Int, Pure]:
    private[raster] def of(value: Int): Width = carry(value)
    def int(value: Width): Int = unwrap(value)

  type Height = Height.T
  object Height extends Newtype[Int, Pure]:
    private[raster] def of(value: Int): Height = carry(value)
    def int(value: Height): Int = unwrap(value)

  def measure(bytes: Vector[Byte]): Option[ImageHeader] =
    def unsigned(index: Int): Int = bytes(index) & 0xff
    def bigShort(index: Int): Int = (unsigned(index) << 8) | unsigned(index + 1)
    def littleShort(index: Int): Int = unsigned(index) | (unsigned(index + 1) << 8)
    def bigInt(index: Int): Int = (bigShort(index) << 16) | bigShort(index + 2)
    def dimensions(width: Int, height: Int): ImageHeader = ImageHeader(Width.of(width), Height.of(height))

    @tailrec def jpeg(offset: Int): Option[ImageHeader] =
      if offset.toLong + 9L >= bytes.length.toLong || unsigned(offset) != 0xff then None
      else
        val marker = unsigned(offset + 1)
        val length = bigShort(offset + 2)
        if length < 2 then None
        else if marker >= 0xc0 && marker <= 0xcf && marker != 0xc4 && marker != 0xc8 && marker != 0xcc then
          Some(dimensions(width = bigShort(offset + 7), height = bigShort(offset + 5)))
        else jpeg(offset + length + 2)

    if bytes.length >= 24 && unsigned(0) == 0x89 && bytes(1) == 'P' && bytes(2) == 'N' && bytes(3) == 'G' then
      Some(dimensions(width = bigInt(16), height = bigInt(20)))
    else if bytes.length >= 10 && bytes(0) == 'G' && bytes(1) == 'I' && bytes(2) == 'F' then
      Some(dimensions(width = littleShort(6), height = littleShort(8)))
    else if bytes.length >= 4 && unsigned(0) == 0xff && unsigned(1) == 0xd8 then jpeg(2)
    else None
