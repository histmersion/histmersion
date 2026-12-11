package com.histmersion.util.basemap

import com.histmersion.util.nonempty.NonEmptyVector

object StatusHints:
  final private case class Missing(name: Basemap.StyleState.Name, layers: NonEmptyVector[Basemap.Text])
  private def available(layers: Vector[Basemap.LayerInfo], layer: Basemap.Layer): Option[Basemap.LayerInfo] =
    layers.find(info =>
      info.layer == layer.wire && info.present == Basemap.LayerInfo.Present.Present && info.error.isEmpty
    )

  def styles(layers: Vector[Basemap.LayerInfo]): Vector[Basemap.StyleState] =
    val dropped = available(layers, Basemap.Layer.Vector).fold(Vector.empty[Basemap.Text])(_.dropped)
    def missing(needs: Vector[Basemap.Text]): Vector[Basemap.Text] = needs.filter(dropped.contains).distinct.sorted
    Vector(
      Basemap.StyleState(
        Basemap.StyleState.Id("readable"),
        Basemap.StyleState.Name("Readable"),
        missing(
          Vector(
            Basemap.Text("boundaries"),
            Basemap.Text("earth"),
            Basemap.Text("landcover"),
            Basemap.Text("landuse"),
            Basemap.Text("places"),
            Basemap.Text("roads"),
            Basemap.Text("water")
          )
        )
      ),
      Basemap.StyleState(
        Basemap.StyleState.Id("physical"),
        Basemap.StyleState.Name("Physical"),
        missing(
          Vector(Basemap.Text("earth"), Basemap.Text("landcover"), Basemap.Text("landuse"), Basemap.Text("water"))
        )
      )
    )

  private def joined(names: NonEmptyVector[Basemap.Text]): Basemap.Text =
    if names.length == 1 then names.head
    else
      Basemap.Text.lifted(
        names.toVector.dropRight(1).map(Basemap.Text.rawOf).mkString(", ") + " and " + Basemap.Text.rawOf(names.last)
      )

  def hints(
      layers: Vector[Basemap.LayerInfo],
      states: Vector[Basemap.StyleState],
      fetchCommand: Basemap.Status.FetchCommand
  ): Vector[Basemap.Status.Hints] =
    val command = Basemap.Status.FetchCommand.rawOf(fetchCommand)
    val vector = available(layers, Basemap.Layer.Vector)
    val labels = available(layers, Basemap.Layer.Labels)
    val narrow = vector.exists(_.kept.exists(value => Basemap.Text.rawOf(value).contains("before the drop list")))
    val legacy = Option.when(narrow)(
      Basemap.Status.Hints.lifted(
        s"The vector layer was fetched before the base map kept land use and natural points: a style " +
          s"can draw only coast, water and land cover from it. One `$command --layer vector` stores the broader " +
          "extract (or `" + command + "` for everything); restyling never needs a download after that."
      )
    )
    val physicalNames = Option.when(vector.isDefined && labels.isEmpty)(
      Basemap.Status.Hints.lifted(
        "The physical names (mountain ranges, deserts, peninsulas, lakes, major rivers, peaks) " +
          s"are not downloaded: `$command --layer labels` adds them (about 20 MB read, about 1.4 MB kept)."
      )
    )
    val lacking = states.flatMap(state => NonEmptyVector.from(state.missing).map(Missing(state.name, _)))
    val incomplete = NonEmptyVector.from(lacking).map { needs =>
      val styleNames = joined(needs.map(state => Basemap.Text.lift.carried(state.name)))
      val layerNames = joined(needs.flatMap(_.layers).distinct.sorted)
      val verb = if needs.length == 1 then "needs" else "need"
      Basemap.Status.Hints.lifted(
        s"${Basemap.Text.rawOf(styleNames)} $verb ${Basemap.Text.rawOf(layerNames)}, which this download " +
          s"left out (basemap.vector.drop): `$command --layer vector --keep-all` stores the vector layer whole (about 1.5 GB at zoom 10; " +
          "`--dry-run` first says how much), or take those layers out of basemap.vector.drop and run `" +
          command + " --layer vector`."
      )
    }
    legacy.toVector ++ physicalNames.toVector ++ incomplete.toVector
