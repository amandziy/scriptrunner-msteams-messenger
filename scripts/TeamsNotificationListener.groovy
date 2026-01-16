/**
 * ScriptRunner Listener: Teams Assignment Notification
 * 
 * This script sends a personal Microsoft Teams message to users when they are
 * assigned a Jira issue. It uses Microsoft Graph API with OAuth 2.0 client
 * credentials flow.
 * 
 * Event: Issue Updated (filters for assignee changes)
 * 
 * Prerequisites:
 * - Azure AD App Registration with Graph API permissions
 * - User emails must match between Jira and Azure AD
 * 
 * @author ScriptRunner Teams Bot
 * @version 1.0.0
 */

// Atlassian Jira Libraries
import com.atlassian.jira.component.ComponentAccessor
import com.atlassian.jira.event.issue.IssueEvent
import com.atlassian.jira.event.type.EventType
import com.atlassian.jira.issue.Issue
import com.atlassian.jira.issue.MutableIssue
import com.atlassian.jira.issue.changehistory.ChangeHistoryManager
import com.atlassian.jira.issue.history.ChangeItemBean
import com.atlassian.jira.issue.priority.Priority
import com.atlassian.jira.issue.issuetype.IssueType
import com.atlassian.jira.project.Project
import com.atlassian.jira.user.ApplicationUser
import com.atlassian.jira.user.util.UserManager

// Groovy and Java Libraries
import groovy.json.JsonSlurper
import groovy.json.JsonOutput
import groovy.transform.Field
import org.apache.log4j.Logger
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

// ============================================================================
// CONFIGURATION - Update these values with your Azure AD credentials
// ============================================================================
// For production, consider using ScriptRunner Script Variables or 
// Jira's credential store instead of hardcoding these values.

def TENANT_ID = "YOUR_AZURE_TENANT_ID"
def CLIENT_ID = "YOUR_AZURE_CLIENT_ID"
def CLIENT_SECRET = "YOUR_AZURE_CLIENT_SECRET"
def JIRA_BASE_URL = "https://your-jira-instance.com"

// Optional: Bot User ID in Azure AD (if different from CLIENT_ID)
// This is the Azure AD user ID of your bot/service account
def BOT_USER_ID = CLIENT_ID

// ============================================================================
// SCRIPT EXECUTION
// ============================================================================

def log = Logger.getLogger("com.scriptrunner.teams.notification")

// Cast event to IssueEvent
def event = event as IssueEvent
def issue = event.issue
def changeLog = event.changeLog

// Exit early if no changelog (not an update event)
if (!changeLog) {
    log.debug("No changelog present, skipping")
    return
}

// Check if assignee was changed
def changeHistoryManager = ComponentAccessor.changeHistoryManager
def changeItems = changeHistoryManager.getChangeItemsForChangeGroup(changeLog)
def assigneeChange = changeItems.find { it.field == "assignee" }

if (!assigneeChange) {
    log.debug("No assignee change detected for issue ${issue.key}")
    return
}

// Skip if assignee was removed (unassigned)
if (!assigneeChange.toString) {
    log.debug("Issue ${issue.key} was unassigned, skipping notification")
    return
}

// Get the new assignee
ApplicationUser assignee = issue.assignee
if (!assignee) {
    log.warn("Could not retrieve assignee for issue ${issue.key}")
    return
}

def assigneeEmail = assignee.emailAddress
if (!assigneeEmail) {
    log.warn("No email address found for assignee: ${assignee.username}")
    return
}

log.info("Processing Teams notification for ${assigneeEmail} on issue ${issue.key}")

try {
    // Step 1: Get OAuth access token from Azure AD
    def accessToken = getAzureAccessToken(TENANT_ID, CLIENT_ID, CLIENT_SECRET, log)
    if (!accessToken) {
        log.error("Failed to obtain Azure AD access token")
        return
    }
    
    // Step 2: Look up Teams user by email
    def teamsUserId = getTeamsUserIdByEmail(assigneeEmail, accessToken, log)
    if (!teamsUserId) {
        log.warn("Teams user not found for email: ${assigneeEmail}")
        return
    }
    
    // Step 3: Create or get 1:1 chat with the user
    def chatId = createOneOnOneChat(teamsUserId, BOT_USER_ID, accessToken, log)
    if (!chatId) {
        log.error("Failed to create chat with user: ${teamsUserId}")
        return
    }
    
    // Step 4: Send notification message
    def messageContent = buildNotificationMessage(issue, JIRA_BASE_URL)
    def success = sendChatMessage(chatId, messageContent, accessToken, log)
    
    if (success) {
        log.info("Successfully sent Teams notification to ${assigneeEmail} for issue ${issue.key}")
    } else {
        log.error("Failed to send Teams notification to ${assigneeEmail} for issue ${issue.key}")
    }
    
} catch (Exception e) {
    log.error("Error sending Teams notification: ${e.message}", e)
}

// ============================================================================
// HELPER FUNCTIONS
// ============================================================================

/**
 * Obtains an OAuth 2.0 access token from Azure AD using client credentials flow.
 */
def getAzureAccessToken(String tenantId, String clientId, String clientSecret, Logger log) {
    def tokenUrl = "https://login.microsoftonline.com/${tenantId}/oauth2/v2.0/token"
    def tokenBody = [
        "client_id=${clientId}",
        "scope=https://graph.microsoft.com/.default",
        "client_secret=${URLEncoder.encode(clientSecret, 'UTF-8')}",
        "grant_type=client_credentials"
    ].join("&")
    
    try {
        def connection = new URL(tokenUrl).openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        connection.connectTimeout = 10000
        connection.readTimeout = 10000
        
        connection.outputStream.withWriter("UTF-8") { writer ->
            writer.write(tokenBody)
        }
        
        if (connection.responseCode == 200) {
            def response = new JsonSlurper().parseText(connection.inputStream.text)
            return response.access_token
        } else {
            def errorResponse = connection.errorStream?.text ?: "Unknown error"
            log.error("Azure AD token request failed: ${connection.responseCode} - ${errorResponse}")
            return null
        }
    } catch (Exception e) {
        log.error("Exception during Azure AD token request: ${e.message}")
        return null
    }
}

/**
 * Looks up a Microsoft Teams user by their email address.
 * Returns the user's Azure AD object ID if found.
 */
def getTeamsUserIdByEmail(String email, String accessToken, Logger log) {
    def encodedEmail = URLEncoder.encode(email, "UTF-8")
    def userUrl = "https://graph.microsoft.com/v1.0/users/${encodedEmail}"
    
    try {
        def connection = new URL(userUrl).openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.setRequestProperty("Authorization", "Bearer ${accessToken}")
        connection.setRequestProperty("Content-Type", "application/json")
        connection.connectTimeout = 10000
        connection.readTimeout = 10000
        
        if (connection.responseCode == 200) {
            def response = new JsonSlurper().parseText(connection.inputStream.text)
            return response.id
        } else if (connection.responseCode == 404) {
            log.warn("User not found in Azure AD: ${email}")
            return null
        } else {
            def errorResponse = connection.errorStream?.text ?: "Unknown error"
            log.error("Graph API user lookup failed: ${connection.responseCode} - ${errorResponse}")
            return null
        }
    } catch (Exception e) {
        log.error("Exception during user lookup: ${e.message}")
        return null
    }
}

/**
 * Gets or creates a 1:1 chat between the bot and a Teams user.
 * 
 * Microsoft Graph API behavior:
 * - If the chat already exists, it returns the existing chat (HTTP 200)
 * - If creating a new chat, it returns the new chat (HTTP 201)
 * - This is idempotent - calling multiple times for the same users is safe
 * 
 * @param userId The Azure AD user ID of the Teams user
 * @param botUserId The Azure AD user/app ID of the bot
 * @param accessToken The OAuth access token
 * @param log Logger instance
 * @return Chat ID if successful, null otherwise
 */
def createOneOnOneChat(String userId, String botUserId, String accessToken, Logger log) {
    def chatUrl = "https://graph.microsoft.com/v1.0/chats"
    
    def chatPayload = JsonOutput.toJson([
        chatType: "oneOnOne",
        members: [
            [
                "@odata.type": "#microsoft.graph.aadUserConversationMember",
                roles: ["owner"],
                "user@odata.bind": "https://graph.microsoft.com/v1.0/users/${userId}"
            ],
            [
                "@odata.type": "#microsoft.graph.aadUserConversationMember",
                roles: ["owner"],
                "user@odata.bind": "https://graph.microsoft.com/v1.0/users/${botUserId}"
            ]
        ]
    ])
    
    try {
        def connection = new URL(chatUrl).openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Authorization", "Bearer ${accessToken}")
        connection.setRequestProperty("Content-Type", "application/json")
        connection.connectTimeout = 10000
        connection.readTimeout = 10000
        
        connection.outputStream.withWriter("UTF-8") { writer ->
            writer.write(chatPayload)
        }
        
        def responseCode = connection.responseCode
        
        if (responseCode == 200) {
            // Existing chat returned
            def response = new JsonSlurper().parseText(connection.inputStream.text)
            log.debug("Using existing chat: ${response.id}")
            return response.id
        } else if (responseCode == 201) {
            // New chat created
            def response = new JsonSlurper().parseText(connection.inputStream.text)
            log.debug("Created new chat: ${response.id}")
            return response.id
        } else {
            def errorResponse = connection.errorStream?.text ?: "Unknown error"
            log.error("Failed to get/create chat: ${responseCode} - ${errorResponse}")
            return null
        }
    } catch (Exception e) {
        log.error("Exception during chat creation: ${e.message}")
        return null
    }
}

/**
 * Sends a message to a Teams chat.
 */
def sendChatMessage(String chatId, String htmlContent, String accessToken, Logger log) {
    def messageUrl = "https://graph.microsoft.com/v1.0/chats/${chatId}/messages"
    
    def messagePayload = JsonOutput.toJson([
        body: [
            contentType: "html",
            content: htmlContent
        ]
    ])
    
    try {
        def connection = new URL(messageUrl).openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Authorization", "Bearer ${accessToken}")
        connection.setRequestProperty("Content-Type", "application/json")
        connection.connectTimeout = 10000
        connection.readTimeout = 10000
        
        connection.outputStream.withWriter("UTF-8") { writer ->
            writer.write(messagePayload)
        }
        
        if (connection.responseCode in [200, 201]) {
            return true
        } else {
            def errorResponse = connection.errorStream?.text ?: "Unknown error"
            log.error("Failed to send message: ${connection.responseCode} - ${errorResponse}")
            return false
        }
    } catch (Exception e) {
        log.error("Exception during message send: ${e.message}")
        return false
    }
}

/**
 * Builds the HTML notification message content.
 */
def buildNotificationMessage(issue, String jiraBaseUrl) {
    def issueUrl = "${jiraBaseUrl}/browse/${issue.key}"
    def priorityName = issue.priority?.name ?: "None"
    def projectName = issue.projectObject?.name ?: "Unknown"
    def issueType = issue.issueType?.name ?: "Issue"
    def reporter = issue.reporter?.displayName ?: "Unknown"
    def summary = escapeHtml(issue.summary ?: "No summary")
    
    return """
        <div style="font-family: Segoe UI, sans-serif;">
            <h3 style="color: #0078D4; margin-bottom: 8px;">📋 Jira Issue Assigned to You</h3>
            <table style="border-collapse: collapse; width: 100%;">
                <tr>
                    <td style="padding: 6px 12px 6px 0; font-weight: bold; color: #666;">Issue:</td>
                    <td style="padding: 6px 0;"><a href="${issueUrl}" style="color: #0078D4; text-decoration: none; font-weight: bold;">${issue.key}</a></td>
                </tr>
                <tr>
                    <td style="padding: 6px 12px 6px 0; font-weight: bold; color: #666;">Summary:</td>
                    <td style="padding: 6px 0;">${summary}</td>
                </tr>
                <tr>
                    <td style="padding: 6px 12px 6px 0; font-weight: bold; color: #666;">Type:</td>
                    <td style="padding: 6px 0;">${issueType}</td>
                </tr>
                <tr>
                    <td style="padding: 6px 12px 6px 0; font-weight: bold; color: #666;">Priority:</td>
                    <td style="padding: 6px 0;">${priorityName}</td>
                </tr>
                <tr>
                    <td style="padding: 6px 12px 6px 0; font-weight: bold; color: #666;">Project:</td>
                    <td style="padding: 6px 0;">${projectName}</td>
                </tr>
                <tr>
                    <td style="padding: 6px 12px 6px 0; font-weight: bold; color: #666;">Reporter:</td>
                    <td style="padding: 6px 0;">${reporter}</td>
                </tr>
            </table>
            <p style="margin-top: 12px;">
                <a href="${issueUrl}" style="background-color: #0078D4; color: white; padding: 8px 16px; text-decoration: none; border-radius: 4px; display: inline-block;">View Issue in Jira</a>
            </p>
        </div>
    """.stripIndent().trim()
}

/**
 * Escapes HTML special characters to prevent XSS.
 */
def escapeHtml(String text) {
    if (!text) return ""
    return text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")
}
