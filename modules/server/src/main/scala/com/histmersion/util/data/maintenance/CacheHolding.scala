package com.histmersion
package util.data.maintenance

import com.histmersion.util.data.TableName
import com.histmersion.util.storage.Location
import com.histmersion.util.storage.Store

enum CacheHolding:
  case InMemory

  case InTables(tables: List[TableName])

  case InStore(location: Location, key: Store.Key)
