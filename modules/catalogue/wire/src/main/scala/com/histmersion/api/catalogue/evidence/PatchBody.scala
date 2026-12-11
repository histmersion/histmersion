package com.histmersion
package api.catalogue.evidence

import api.kernel.WireConfig.given
import kernel.boundary.json.NewtypeJson.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

final case class PatchBody(
    quote: Option[Attestation.Quote],
    prefix: Option[Attestation.Prefix],
    suffix: Option[Attestation.Suffix],
    charStart: Option[Attestation.CharStart],
    charEnd: Option[Attestation.CharEnd],
    chunkOrd: Option[Attestation.ChunkOrd],
    page: Option[Attestation.PageLabel],
    canvas: Option[Attestation.Canvas],
    xywh: Option[Attestation.Xywh],
    ctsUrn: Option[Attestation.CtsUrn],
    note: Option[Attestation.Note],
) derives KindlingsJsonValueCodec,
      KindlingsSchema
