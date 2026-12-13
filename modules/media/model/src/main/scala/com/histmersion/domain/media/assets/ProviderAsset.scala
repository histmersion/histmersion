package com.histmersion
package domain.media.assets

final case class ProviderAsset(
    provider: Asset.Provider,
    key: Asset.Key,
    figure: NewFigure,
    thumbnail: Option[NewFigure],
    rights: Rights,
    page: Asset.Url,
    original: Option[Asset.Url],
    kind: Option[Asset.Kind]
)
