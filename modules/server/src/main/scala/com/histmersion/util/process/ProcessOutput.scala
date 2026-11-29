package com.histmersion
package util.process

import com.histmersion.util.storage.Store

enum ProcessOutput:
  case Piped

  case AppendTo(store: Store, key: Store.Key)

  case WriteTo(store: Store, key: Store.Key)

  case Discarded
