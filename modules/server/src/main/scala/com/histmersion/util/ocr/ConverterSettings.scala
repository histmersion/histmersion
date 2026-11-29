package com.histmersion
package util.ocr

final case class ConverterSettings(
    url: ConverterUrl,
    timeout: Seconds,
    dpi: Dpi,
    maxImage: Pixels,
    perPage: Seconds,
    perPageQuality: Seconds,
    perScannedPage: Seconds
)
