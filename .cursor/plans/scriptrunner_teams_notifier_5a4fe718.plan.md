---
name: ScriptRunner Teams Notifier
overview: Create a ScriptRunner Listener for Jira DC that triggers on issue assignment events and sends a personal Teams message to the assignee via Microsoft Graph API, mapping users by their email address.
todos:
  - id: azure-setup
    content: Document Azure AD app registration with required Graph API permissions
    status: completed
  - id: listener-script
    content: Create TeamsNotificationListener.groovy with OAuth and Graph API integration
    status: completed
  - id: config-guide
    content: Write ScriptRunner listener configuration steps
    status: completed
---

# ScriptRunner Teams Assignment Notification Job

## Architecture Overview

```mermaid
sequenceDiagram
    participant Jira as Jira DC
    participant SR as ScriptRunner Listener
    participant Azure as Azure AD
    participant Graph as MS Graph API
    participant Teams as MS Teams

    Jira->>SR: Issue Assigned Event
    SR->>SR: Extract assignee email
    SR->>Azure: Get OAuth token (client credentials)
    Azure-->>SR: Access token
    SR->>Graph: GET /users/{email}
    Graph-->>SR: Teams user ID
    SR->>Graph: POST /chats (create 1:1 chat)
    Graph-->>SR: Chat ID
    SR->>Graph: POST /chats/{id}/messages
    Graph-->>SR: Message sent
    Teams-->>Teams: User receives notification
```

## Prerequisites

### 1. Azure AD App Registration

You need an Azure AD application with the following:

- **Application (client) ID** and **Client Secret**
- **API Permissions** (Application type, not Delegated):
  - `User.Read.All` - to look up Teams users by email
  - `Chat.Create` - to create 1:1 chats
  - `ChatMessage.Send` - to send messages in chats
- Admin consent granted for these permissions

### 2. Jira Configuration

- Bot user with appropriate Jira permissions to read issues
- ScriptRunner for Jira DC installed

---

## Implementation

### File 1: `TeamsNotificationListener.groovy`

This is the main ScriptRunner Listener script that will be configured in Jira.

```groovy
import com.atlassian.jira.component.ComponentAccessor
import com.atlassian.jira.event.issue.IssueEvent
import com.atlassian.jira.event.type.EventType
import groovy.json.JsonSlurper
import groovy.json.JsonOutput

// ============ CONFIGURATION ============
def TENANT_ID = "YOUR_AZURE_TENANT_ID"
def CLIENT_ID = "YOUR_AZURE_CLIENT_ID"
def CLIENT_SECRET = "YOUR_AZURE_CLIENT_SECRET"
def JIRA_BASE_URL = "https://your-jira-instance.com"
// ========================================

def event = event as IssueEvent
def issue = event.issue
def changeLog = event.changeLog

// Only process if assignee was changed
if (!changeLog) return

def changeItems = ComponentAccessor.changeHistoryManager.getChangeItemsForChangeGroup(changeLog)
def assigneeChange = changeItems.find { it.field == "assignee" }

if (!assigneeChange || !assigneeChange.toString) return

// Get the new assignee
def assignee = issue.assignee
if (!assignee) return

def assigneeEmail = assignee.emailAddress
if (!assigneeEmail) {
    log.warn("No email found for assignee: ${assignee.username}")
    return
}

// Get OAuth token from Azure AD
def tokenUrl = "https://login.microsoftonline.com/${TENANT_ID}/oauth2/v2.0/token"
def tokenBody = "client_id=${CLIENT_ID}&scope=https://graph.microsoft.com/.default&client_secret=${URLEncoder.encode(CLIENT_SECRET, 'UTF-8')}&grant_type=client_credentials"

def tokenResponse = new URL(tokenUrl).openConnection().with { conn ->
    conn.requestMethod = "POST"
    conn.doOutput = true
    conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
    conn.outputStream.write(tokenBody.bytes)
    conn.inputStream.text
}

def accessToken = new JsonSlurper().parseText(tokenResponse).access_token

// Look up Teams user by email
def graphHeaders = ["Authorization": "Bearer ${accessToken}", "Content-Type": "application/json"]
def userResponse = new URL("https://graph.microsoft.com/v1.0/users/${URLEncoder.encode(assigneeEmail, 'UTF-8')}").openConnection().with { conn ->
    conn.setRequestProperty("Authorization", "Bearer ${accessToken}")
    if (conn.responseCode == 200) {
        return new JsonSlurper().parseText(conn.inputStream.text)
    }
    return null
}

if (!userResponse) {
    log.warn("Teams user not found for email: ${assigneeEmail}")
    return
}

def teamsUserId = userResponse.id

// Create 1:1 chat with the user
def chatPayload = JsonOutput.toJson([
    chatType: "oneOnOne",
    members: [
        [
            "@odata.type": "#microsoft.graph.aadUserConversationMember",
            roles: ["owner"],
            "user@odata.bind": "https://graph.microsoft.com/v1.0/users/${teamsUserId}"
        ],
        [
            "@odata.type": "#microsoft.graph.aadUserConversationMember",
            roles: ["owner"],
            "user@odata.bind": "https://graph.microsoft.com/v1.0/users/${CLIENT_ID}"  // Bot user
        ]
    ]
])

def chatResponse = new URL("https://graph.microsoft.com/v1.0/chats").openConnection().with { conn ->
    conn.requestMethod = "POST"
    conn.doOutput = true
    conn.setRequestProperty("Authorization", "Bearer ${accessToken}")
    conn.setRequestProperty("Content-Type", "application/json")
    conn.outputStream.write(chatPayload.bytes)
    new JsonSlurper().parseText(conn.inputStream.text)
}

def chatId = chatResponse.id

// Send the notification message
def issueUrl = "${JIRA_BASE_URL}/browse/${issue.key}"
def messagePayload = JsonOutput.toJson([
    body: [
        contentType: "html",
        content: """
            <p><strong>Jira Issue Assigned to You</strong></p>
            <p><b>${issue.key}</b>: ${issue.summary}</p>
            <p>Priority: ${issue.priority?.name ?: 'None'}</p>
            <p>Project: ${issue.projectObject.name}</p>
            <p><a href='${issueUrl}'>View Issue in Jira</a></p>
        """
    ]
])

new URL("https://graph.microsoft.com/v1.0/chats/${chatId}/messages").openConnection().with { conn ->
    conn.requestMethod = "POST"
    conn.doOutput = true
    conn.setRequestProperty("Authorization", "Bearer ${accessToken}")
    conn.setRequestProperty("Content-Type", "application/json")
    conn.outputStream.write(messagePayload.bytes)
    
    if (conn.responseCode in [200, 201]) {
        log.info("Teams notification sent to ${assigneeEmail} for issue ${issue.key}")
    } else {
        log.error("Failed to send Teams message: ${conn.responseCode}")
    }
}
```

---

## ScriptRunner Configuration Steps

1. **Navigate to**: Jira Administration > Manage apps > ScriptRunner > Script Listeners

2. **Create New Listener**:

   - **Event**: `Issue Assigned` (or use `Issue Updated` and filter for assignee changes in script)
   - **Project(s)**: Select specific projects or leave blank for all
   - **Script**: Paste the Groovy script above

3. **Update Configuration Variables**:

   - Replace `YOUR_AZURE_TENANT_ID` with your Azure tenant ID
   - Replace `YOUR_AZURE_CLIENT_ID` with your app registration client ID
   - Replace `YOUR_AZURE_CLIENT_SECRET` with your client secret
   - Replace `JIRA_BASE_URL` with your Jira instance URL

---

## Security Recommendations

1. **Store credentials securely**: Use ScriptRunner's Script Variables or Jira's credential store instead of hardcoding secrets in the script

2. **Cache OAuth tokens**: The token is valid for ~1 hour; consider caching to reduce API calls

3. **Add error handling**: Wrap API calls in try-catch blocks for production use

4. **Rate limiting**: Microsoft Graph API has rate limits; add retry logic if processing many assignments

---

## Testing

1. Assign an issue to a test user whose email exists in both Jira and Teams
2. Verify the user receives a personal Teams message from the bot
3. Check ScriptRunner logs for any errors: Jira Administration > Manage apps > ScriptRunner > Script Listeners > View Logs