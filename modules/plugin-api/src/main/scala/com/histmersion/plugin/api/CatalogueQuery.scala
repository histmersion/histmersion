package com.histmersion
package plugin.api

import scala.language.experimental.safe

final case class CatalogueQuery(
    from: Option[Year],
    to: Year,
    area: Option[(Longitude, Latitude, Longitude, Latitude)] = None
) derives CanEqual
