package com.histmersion
package plugin.api

import scala.language.experimental.safe

final case class MediaRendition(
    mime: MediaRendition.Mime,
    width: Option[MediaRendition.Width] = None,
    height: Option[MediaRendition.Height] = None,
    bytes: Option[MediaRendition.Bytes] = None,
    thumbWidth: Option[MediaRendition.ThumbWidth] = None,
    thumbHeight: Option[MediaRendition.ThumbHeight] = None
) derives CanEqual

object MediaRendition:
  type Mime = Mime.T
  object Mime extends Plugin.Value[String]
  type Width = Width.T
  object Width extends Plugin.Value[Int]
  type Height = Height.T
  object Height extends Plugin.Value[Int]
  type Bytes = Bytes.T
  object Bytes extends Plugin.Value[Long]
  type ThumbWidth = ThumbWidth.T
  object ThumbWidth extends Plugin.Value[Int]
  type ThumbHeight = ThumbHeight.T
  object ThumbHeight extends Plugin.Value[Int]
