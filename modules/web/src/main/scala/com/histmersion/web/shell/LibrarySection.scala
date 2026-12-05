package com.histmersion.web.shell

enum LibrarySection(val slug: String, val label: String) derives CanEqual:
  case Sources extends LibrarySection("sources", "Sources")
  case Articles extends LibrarySection("articles", "Articles")
  case Upload extends LibrarySection("upload", "Upload")
  case Doi extends LibrarySection("doi", "Add by DOI")
  case Merge extends LibrarySection("merge", "Merge")
