package com.histmersion.config.library

import hearth.kindlings.sconfigderivation.ConfigReader

final case class LibrarySettings(pageSize: Int, publicUrl: String) derives ConfigReader
