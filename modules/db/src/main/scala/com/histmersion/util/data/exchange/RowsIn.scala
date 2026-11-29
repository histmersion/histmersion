package com.histmersion
package util.data.exchange

import com.histmersion.util.data.exchange.BundleImport

final case class RowsIn(stage: ImportStage, rank: ImportRank, write: BundleImport.Writer => Unit)
