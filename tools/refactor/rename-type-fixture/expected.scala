package sample

import domain.media.assets.{MediaItem, PictureTarget}

final case class MediaItem(targets: Vector[PictureTarget])
object MediaItem:
  final case class Query(text: Option[String])

trait ReadService:
  def show: MediaItem
  def list(query: MediaItem.Query): Vector[MediaItem]
  val recorded = "Picture"
  val PictureExtra = 1
