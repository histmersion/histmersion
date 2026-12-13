package sample

import domain.media.assets.{Picture, PictureTarget}

final case class Picture(targets: Vector[PictureTarget])
object Picture:
  final case class Query(text: Option[String])

trait ReadService:
  def show: Picture
  def list(query: Picture.Query): Vector[Picture]
  val recorded = "Picture"
  val PictureExtra = 1
