package com.histmersion
package domain.media.assets

import api.media.assets.Asset as WireAsset
import api.media.pictures.Picture
import domain.catalogue.maptiles.{MapTileService, TileCell, TileFeatures}
import kernel.boundary.json.Uuid

final class PictureMapProjection extends MediaMapLayer.Projection:
  def candidate(found: MediaItem.Geo): TileCell.Candidate =
    import TileFeatures.{Key as K, Value as V}
    val picture = found.picture
    val uid = Uuid.written(picture.uid)
    val (source, provider, page) = picture.origin match
      case Asset.Origin.Source(source, page, _)        => (Some(source), None, page)
      case Asset.Origin.Provider(provider, _, page, _) => (None, Some(provider), page)
    val thumbnail = Option.when(picture.thumbnail == MediaItem.Thumbnail.Stored)(
      Picture.Url.thumbnail(WireAsset.Uid.lift.carried(picture.uid))
    )
    TileCell.Candidate(
      key = TileCell.Key.lift.carried(uid),
      lat = found.point.lat,
      lon = found.point.lon,
      middle = TileFeatures.Real.middle(start = found.period.start, end = found.period.end),
      undated = MapTileService.Undated.Exclude,
      properties = Vector(K.Uid -> V.Text(TileFeatures.Text.lift.carried(uid))) ++
        source.map(value => K.Citekey -> V.Text(TileFeatures.Text.lift.carried(value))) ++
        Vector(K.AssetName -> V.Text(TileFeatures.Text.lift.carried(picture.name))) ++
        picture.kind.map(value => K.Kind -> V.Text(PictureMapProjection.kind(value))) ++
        found.period.start.map(value => K.PeriodStart -> V.Whole(TileFeatures.Whole.lift.carried(value))) ++
        found.period.end.map(value => K.PeriodEnd -> V.Whole(TileFeatures.Whole.lift.carried(value))) ++
        picture.caption.map(value => K.Caption -> V.Text(TileFeatures.Text.lift.carried(value))) ++
        provider.map(value => K.Provider -> V.Text(TileFeatures.Text.lift.carried(value))) ++
        picture.rights.statement.map(value => K.License -> V.Text(TileFeatures.Text.lift.carried(value))) ++
        picture.rights.credit.map(value => K.Credit -> V.Text(TileFeatures.Text.lift.carried(value))) ++
        thumbnail.map(value => K.ThumbUrl -> V.Text(TileFeatures.Text.lift.carried(value))) ++
        page.map(value => K.SourceUrl -> V.Text(TileFeatures.Text.lift.carried(value))) ++
        picture.rights.url.map(value => K.LicenseUrl -> V.Text(TileFeatures.Text.lift.carried(value))) ++
        picture.rights.author.map(value => K.Author -> V.Text(TileFeatures.Text.lift.carried(value)))
    )

object PictureMapProjection:
  private def kind(value: Asset.Kind): TileFeatures.Text = value match
    case Asset.Kind.Figure => TileFeatures.Text("figure")
    case Asset.Kind.Photo  => TileFeatures.Text("photo")
    case Asset.Kind.Map    => TileFeatures.Text("map")
    case Asset.Kind.Plan   => TileFeatures.Text("plan")
    case Asset.Kind.Scan   => TileFeatures.Text("scan")
