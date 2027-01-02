package com.histmersion
package server

import kernel.Like
import util.database.TestDatabase

final class PostgresAsciiAssetServiceSuite extends PostgresAssetServiceSuite:
  override protected def folding: Like.Folding = Like.Folding.Ascii
  override protected def collation: TestDatabase.Collation = TestDatabase.Collation.Cluster
  override protected def scratch: String = "media_assets_ascii"
