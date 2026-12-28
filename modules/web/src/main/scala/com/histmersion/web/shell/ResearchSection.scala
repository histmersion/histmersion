package com.histmersion
package web.shell

enum ResearchSection(val slug: String, val label: String) derives CanEqual:
  case Overview extends ResearchSection("overview", "Overview")
  case State extends ResearchSection("state", "State")
  case Decisions extends ResearchSection("decisions", "Needs your decision")
  case Goals extends ResearchSection("goals", "Goals")
  case Activity extends ResearchSection("activity", "Activity")
  case Backlog extends ResearchSection("backlog", "Backlog")
  case Acquire extends ResearchSection("acquire", "To acquire")
  case Models extends ResearchSection("models", "AI models and limits")
