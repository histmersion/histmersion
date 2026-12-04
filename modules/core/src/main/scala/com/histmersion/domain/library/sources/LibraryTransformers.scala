package com.histmersion
package domain.library.sources

import io.scalaland.chimney.Transformer
import io.scalaland.chimney.dsl.*
import com.histmersion.api.{Api, GeoPoint, ListPatch, Write}
import com.histmersion.api.catalogue.{
  Latitude as WireLatitude,
  Longitude as WireLongitude,
  Period as WirePeriod,
  Year as WireYear
}
import com.histmersion.api.library.{
  Citekey as WireCitekey,
  Edge as WireEdge,
  EdgesPatch,
  Finding as WireFinding,
  FindingsPatch,
  MetadataField,
  MetadataPatch,
  Source as WireSource
}
import com.histmersion.domain.ListEdit
import com.histmersion.domain.library.{Edge, Source}
import com.histmersion.domain.library.workflows.TwinTransformers

object LibraryTransformers extends TwinTransformers:
  given yearIn: Transformer[WireYear, Year] = storedYear
  given yearOut: Transformer[Year, WireYear] = wireYear
  given boundIn: Transformer[WireYear, Source.Bound] = Source.Bound.stored(_)
  given latitudeIn: Transformer[WireLatitude, Latitude] = Latitude.stored(_)
  given longitudeIn: Transformer[WireLongitude, Longitude] = Longitude.stored(_)
  given targetIn: Transformer[WireCitekey, Edge.Target] = Edge.Target.stored(_)
  given targetOut: Transformer[Edge.Target, WireCitekey] = WireCitekey.stored(_)
  given findingRemoveIn: Transformer[FindingsPatch.Remove, Source.Finding.Id] = Source.Finding.Id.stored(_)
  given tagIn: Transformer[Write.ListItem, Source.Tags] = Source.Tags.stored(_)
  given periodIn: Transformer[WirePeriod, Option[Period]] =
    p => Period.from(p.start.transformInto[Year], p.end.transformInto[Year]).toOption
  given periodOut: Transformer[Period, WirePeriod] =
    p => WirePeriod(p.start.transformInto[WireYear], p.end.transformInto[WireYear])
  given geoIn: Transformer[GeoPoint, LatLon] = g =>
    LatLon(g.lat.transformInto[Latitude], g.lon.transformInto[Longitude])
  given geoOut: Transformer[LatLon, GeoPoint] = Transformer.derive
  given edgeIn: Transformer[WireEdge, Edge] = Transformer.derive
  given edgeOut: Transformer[Edge, WireEdge] = Transformer.derive
  given edgeInputIn: Transformer[WireEdge.Input, Edge.Input] = Transformer.derive
  given findingIn: Transformer[WireFinding, Source.Finding] =
    Transformer
      .define[WireFinding, Source.Finding]
      .withFieldComputed(_.period, f => f.period.flatMap(_.transformInto[Option[Period]]))
      .buildTransformer
  given findingOut: Transformer[Source.Finding, WireFinding] = Transformer.derive
  given findingInputIn: Transformer[WireFinding.Input, Source.Finding.Input] = Transformer.derive
  given sourceIn: Transformer[WireSource, Source] =
    Transformer
      .define[WireSource, Source]
      .withFieldComputed(_.period, s => s.period.flatMap(_.transformInto[Option[Period]]))
      .buildTransformer
  given sourceOut: Transformer[Source, WireSource] = Transformer.derive
  given putIn: Transformer[WireSource.Put, Source.Put] = Transformer.derive
  given fieldIn: Transformer[MetadataField, Source.Patch.Metadata.Field] = Transformer.derive
  given metadataIn: Transformer[MetadataPatch, Source.Patch.Metadata] = Transformer.derive
  given tagsIn: Transformer[ListPatch, ListEdit[Source.Tags]] = Transformer.derive
  given findingsIn: Transformer[FindingsPatch, Source.Patch.Findings] = Transformer.derive
  given edgesIn: Transformer[EdgesPatch, Source.Patch.Edges] = Transformer.derive
  given spanIn: Transformer[WirePeriod.Input, Source.Patch.Span] = Transformer.derive
  given patchIn: Transformer[WireSource.Patch, Source.Patch] = Transformer.derive
  given boundOut: Transformer[Source.Bound, WireYear] = WireYear.stored(_)
  given tagOut: Transformer[Source.Tags, Write.ListItem] = Write.ListItem.stored(_)
  given findingRemoveOut: Transformer[Source.Finding.Id, FindingsPatch.Remove] = FindingsPatch.Remove.stored(_)
  given findingInputOut: Transformer[Source.Finding.Input, WireFinding.Input] = Transformer.derive
  given edgeInputOut: Transformer[Edge.Input, WireEdge.Input] = Transformer.derive
  given fieldOut: Transformer[Source.Patch.Metadata.Field, MetadataField] = Transformer.derive
  given metadataOut: Transformer[Source.Patch.Metadata, MetadataPatch] = Transformer.derive
  given tagsOut: Transformer[ListEdit[Source.Tags], ListPatch] = Transformer.derive
  given findingsOut: Transformer[Source.Patch.Findings, FindingsPatch] = Transformer.derive
  given edgesOut: Transformer[Source.Patch.Edges, EdgesPatch] = Transformer.derive
  given spanOut: Transformer[Source.Patch.Span, WirePeriod.Input] = Transformer.derive
  given patchOut: Transformer[Source.Patch, WireSource.Patch] = Transformer.derive
  given refusalOut: Transformer[Source.Refusal, Api.Error] = r =>
    r.part.fold(Write.invalid(r.problem)) {
      case Source.Refusal.Part.Period => Write.invalid(r.problem, Api.Error.Field.Period.code)
      case Source.Refusal.Part.Status => Write.invalid(r.problem, Api.Error.Field.Status.code)
    }
