package com.histmersion.util.jobs.stored

import com.augustnagro.magnum.DbCodec

final case class Row(name: String, year: Long) derives DbCodec
