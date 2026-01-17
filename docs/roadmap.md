# Roadmap & Future Enhancements

## Current State

| Feature | Status | Script |
|---------|--------|--------|
| Notify assignee (personal chat) | ✅ Complete | `TeamsNotificationListener.groovy` |
| Notify channels on assignment | ✅ Complete | `TeamsChannelNotificationListener.groovy` |

---

## Phase 1: Extended Event Support

### 1.1 Issue Created Notifications

**Goal:** Notify users/channels when new issues are created

**Implementation:**
```groovy
// Event to listen: ISSUE_CREATED
def event = event as IssueEvent
if (event.eventTypeId != EventType.ISSUE_CREATED_ID) return

def reporter = issue.reporter
def watchers = ComponentAccessor.watcherManager.getWatchers(issue, Locale.ENGLISH)
```

**Notify:**
- Reporter (confirmation)
- Project lead
- Configured watchers
- Team channel

---

### 1.2 Issue Commented Notifications

**Goal:** Notify mentioned users and issue participants when comments are added

**Implementation:**
```groovy
// Event to listen: ISSUE_COMMENTED
def comment = event.comment
def mentionedUsers = extractMentions(comment.body)  // Parse [~username] mentions
def assignee = issue.assignee
def reporter = issue.reporter
```

**Notify:**
- @mentioned users in comment
- Assignee (if not the commenter)
- Reporter (if not the commenter)
- Previous commenters (optional)

---

### 1.3 Status Transition Notifications

**Goal:** Notify stakeholders when issues change status

**Implementation:**
```groovy
// Detect status change in changelog
def statusChange = changeItems.find { it.field == "status" }
if (!statusChange) return

def fromStatus = statusChange.fromString
def toStatus = statusChange.toString
```

**Notify based on status:**
| Transition | Notify |
|------------|--------|
| → In Progress | Assignee, Reporter |
| → In Review | Reviewers, QA team |
| → Done | Reporter, Stakeholders |
| → Blocked | Project lead, Team channel |

---

### 1.4 Due Date Approaching Notifications

**Goal:** Proactive notifications before due dates

**Implementation:** Scheduled Job (not listener)
```groovy
// ScriptRunner Scheduled Job - Run daily
def jqlQuery = "duedate <= 3d AND duedate >= 0d AND status != Done"
def issues = searchService.search(user, jqlQuery)

issues.each { issue ->
    def daysUntilDue = calculateDaysUntilDue(issue.dueDate)
    notifyAssignee(issue, "Due in ${daysUntilDue} day(s)")
}
```

---

### 1.5 SLA Breach Notifications

**Goal:** Alert when SLA thresholds are breached

**Implementation:** Scheduled Job + Event Listener
```groovy
// Check SLA metrics (if using Jira Service Management)
def slaService = ComponentAccessor.getOSGiComponentInstanceOfType(SLAService)
def breachedIssues = findBreachedSLAs()

breachedIssues.each { issue ->
    notifyChannel(issue, "⚠️ SLA BREACHED")
    notifyAssignee(issue, "Urgent: SLA breached")
}
```

---

## Phase 2: Enhanced Notification Features

### 2.1 Digest/Summary Notifications

**Goal:** Reduce notification fatigue with periodic summaries

```groovy
// Scheduled job - Run every 4 hours or daily
def userActivities = collectUserActivities(since: lastRun)

userActivities.each { userId, activities ->
    if (activities.size() > THRESHOLD) {
        sendDigest(userId, activities)
    } else {
        activities.each { sendIndividual(it) }
    }
}
```

---

### 2.2 Priority-Based Routing

**Goal:** Route critical issues differently

```groovy
def priorityRouting = [
    "Blocker": [method: "personal", urgent: true, channel: true],
    "Critical": [method: "personal", urgent: true, channel: true],
    "High": [method: "personal", channel: true],
    "Medium": [method: "personal"],
    "Low": [method: "digest"]
]
```

---

## Phase 3: Infrastructure Improvements

### 3.1 Token Caching

**Current:** New token requested for each notification
**Improved:** Cache tokens for ~55 minutes

```groovy
@Field static tokenCache = [:]
@Field static tokenExpiry = [:]

def getToken(tenantId, clientId, clientSecret) {
    def key = "${tenantId}:${clientId}"
    if (tokenCache[key] && System.currentTimeMillis() < tokenExpiry[key]) {
        return tokenCache[key]
    }
    def token = requestNewToken(tenantId, clientId, clientSecret)
    tokenCache[key] = token
    tokenExpiry[key] = System.currentTimeMillis() + 55 * 60 * 1000
    return token
}
```

---

### 3.2 Async Processing / Queue

**Goal:** Don't block Jira events with slow API calls

```
┌─────────────┐    ┌─────────────┐    ┌─────────────┐    ┌─────────────┐
│   Jira      │───▶│   Queue     │───▶│   Worker    │───▶│   Teams     │
│   Event     │    │   (Redis/   │    │   Process   │    │   API       │
│             │    │    DB)      │    │             │    │             │
└─────────────┘    └─────────────┘    └─────────────┘    └─────────────┘
```

**Options:**
- ScriptRunner's built-in async
- External message queue (Redis, RabbitMQ)
- Database table as queue

---

### 3.3 Retry Logic with Exponential Backoff

```groovy
def sendWithRetry(Closure action, int maxRetries = 3) {
    def lastException = null
    for (int i = 0; i < maxRetries; i++) {
        try {
            return action()
        } catch (Exception e) {
            lastException = e
            def waitTime = Math.pow(2, i) * 1000  // 1s, 2s, 4s
            Thread.sleep(waitTime as long)
        }
    }
    throw lastException
}
```

---

### 3.4 Centralized Configuration

**Goal:** Move configuration out of scripts

**Options:**

| Option | Pros | Cons |
|--------|------|------|
| ScriptRunner Variables | Built-in, encrypted | Per-script, no UI |
| Jira Properties | Accessible, API | Not encrypted |
| External Config Service | Flexible, UI | Additional infrastructure |
| Database Table | Queryable, audit | Requires setup |

---

### 3.5 Monitoring & Alerting

```groovy
// Add metrics collection
def metrics = [
    notificationsSent: 0,
    notificationsFailed: 0,
    avgResponseTime: 0,
    apiErrors: []
]

// Send to monitoring system
sendMetrics(metrics)
```

**Dashboard:**
- Notifications sent per day
- Failure rate
- API response times
- Error breakdown

---

## Obstacles & Limitations

### Microsoft Graph API Limits

| Limit | Value | Impact |
|-------|-------|--------|
| **Rate limit** | ~10,000 requests/10 min/app | High-volume Jira could hit this |
| **Token lifetime** | 1 hour | Need caching/refresh logic |
| **Message size** | 28 KB | Large issue descriptions may truncate |
| **Throttling** | 429 responses | Need retry logic |

**Mitigation:**
- Implement token caching
- Add exponential backoff retry
- Batch notifications where possible
- Monitor and alert on rate limit approaching

---

### Network & Connectivity

| Issue | Impact | Mitigation |
|-------|--------|------------|
| **Firewall blocks** | Can't reach Graph API | Whitelist Microsoft endpoints |
| **Proxy required** | HTTP connections fail | Configure proxy in script |
| **SSL/TLS issues** | Certificate errors | Update Java truststore |
| **Timeout** | Slow responses | Increase timeout, async processing |

**Required Endpoints:**
```
login.microsoftonline.com (port 443)
graph.microsoft.com (port 443)
outlook.office.com (port 443) - for webhooks
```

---

### User Mapping Challenges

| Issue | Impact | Mitigation |
|-------|--------|------------|
| **Email mismatch** | User not found in Azure AD | Maintain mapping table |
| **Multiple domains** | Jira email ≠ Teams email | Domain mapping config |
| **External users** | Guests may not be findable | Handle gracefully, skip |
| **Disabled accounts** | User exists but can't receive | Check user status |

**Solution: User Mapping Service**
```groovy
def mapJiraUserToTeams(String jiraEmail) {
    // Try direct match
    def teamsUser = lookupByEmail(jiraEmail)
    if (teamsUser) return teamsUser
    
    // Try domain mapping
    def mappedEmail = applyDomainMapping(jiraEmail)
    teamsUser = lookupByEmail(mappedEmail)
    if (teamsUser) return teamsUser
    
    // Try custom mapping table
    return lookupInMappingTable(jiraEmail)
}
```

---

### Jira-Side Limitations

| Limitation | Impact | Workaround |
|------------|--------|------------|
| **ScriptRunner execution timeout** | Long-running scripts killed | Async processing |
| **Event ordering** | Events may arrive out of order | Include timestamps |
| **Clustered DC** | Script runs on one node | Use shared cache/DB |
| **Upgrade compatibility** | API changes between versions | Version checks |

---

### Teams-Side Limitations

| Limitation | Impact | Workaround |
|------------|--------|------------|
| **Bot must be installed** | Can't message users who haven't interacted | Pre-install org-wide |
| **Channel posting requires bot in team** | Limited channel access | Install in all teams |
| **No message editing via webhook** | Can't update sent messages | Use Graph API instead |

---

### Security & Compliance

| Concern | Risk | Mitigation |
|---------|------|------------|
| **Secrets in scripts** | Credentials exposed in source | Use ScriptRunner variables |
| **Data in transit** | Information leakage | HTTPS only, verify certs |
| **Audit requirements** | Compliance tracking | Log all notifications |
| **Data residency** | Data crossing boundaries | Check Microsoft region settings |
| **PII in messages** | Privacy concerns | Minimize data, allow opt-out |

---

### Scalability Concerns

```
Notifications/Day vs. Infrastructure Need

     10K │                              ┌─────────────────┐
         │                              │ Queue + Workers │
         │                          ┌───┤ External Cache  │
         │                          │   │ Monitoring      │
      1K │              ┌───────────┤   └─────────────────┘
         │              │           │
         │          ┌───┤           │   ┌─────────────────┐
         │          │   │           └───│ Token Caching   │
     100 │      ┌───┤   │               │ Retry Logic     │
         │      │   │   │               └─────────────────┘
         │  ┌───┤   │   │
      10 │──┤   │   │   │               ┌─────────────────┐
         │  │   │   │   └───────────────│ Basic Script    │
         │  │   │   │                   │ Works Fine      │
       1 │──┴───┴───┴───────────────────└─────────────────┘
         └────────────────────────────────────────────────▶
              Small   Medium   Large   Enterprise
```

---

## Immediate Next Steps

1. Implement token caching
2. Add retry logic with exponential backoff
3. Improve error handling and logging
4. Move secrets to ScriptRunner variables
