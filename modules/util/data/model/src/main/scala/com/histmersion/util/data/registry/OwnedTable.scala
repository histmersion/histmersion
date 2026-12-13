package com.histmersion
package util.data.registry

import util.database.Schema

final case class OwnedTable(name: Schema.Table) derives CanEqual
