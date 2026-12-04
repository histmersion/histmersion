package com.histmersion.util.jobs.stored

enum StoredCreator(val document: String):
  case Unrecorded extends StoredCreator("""{"kind": "unknown"}""")
