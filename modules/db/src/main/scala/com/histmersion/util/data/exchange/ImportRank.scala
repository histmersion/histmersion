package com.histmersion
package util.data.exchange

import io.github.iltotore.iron.*

type ImportRank = ImportRank.T
object ImportRank extends Newtype[Int, Pure]:
  extension (rank: ImportRank)
    def rows(write: BundleImport.Writer => Unit): RowsIn = RowsIn(ImportStage.Rows, rank, write)
    def afterBlobs(write: BundleImport.Writer => Unit): RowsIn = RowsIn(ImportStage.AfterBlobs, rank, write)
