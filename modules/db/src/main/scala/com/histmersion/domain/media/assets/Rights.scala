package com.histmersion
package domain.media.assets

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

final case class Rights(
    license: Rights.License,
    licenseUrl: Option[Rights.LicenseUrl],
    author: Option[Rights.Author],
    credit: Rights.Credit
)

object Rights:
  export ProviderAsset.License
  export ProviderAsset.LicenseUrl
  export ProviderAsset.Author
  export ProviderAsset.Credit
