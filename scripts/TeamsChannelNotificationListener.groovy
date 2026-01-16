/**
 * ScriptRunner Listener: Teams Channel Assignment Notification
 * 
 * This script posts notifications to Microsoft Teams channels when Jira issues
 * are assigned. Channels can be configured per project or as a default.
 * 
 * Supports two notification methods:
 * 1. Incoming Webhooks (simpler setup, per-channel URLs)
 * 2. Graph API (requires bot installed in team)
 * 
 * Event: Issue Updated (filters for assignee changes)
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
// CONFIGURATION
// ============================================================================

def JIRA_BASE_URL = "https://your-jira-instance.com"

// Choose notification method: "webhook" or "graph_api"
def NOTIFICATION_METHOD = "webhook"

// ============================================================================
// CHANNEL CONFIGURATION - Local list of channels to notify
// ============================================================================
// 
// Map project keys to Teams channels. You can configure:
// - Specific project -> specific channel(s)
// - "*" as default for all unmatched projects
// - Multiple channels per project (as a list)
//
// For WEBHOOK method: Use the Incoming Webhook URLs
// For GRAPH_API method: Use "teamId:channelId" format
//

def CHANNEL_CONFIG = [
    // Webhook URLs (if using NOTIFICATION_METHOD = "webhook")
    webhook: [
        // Project-specific channels
        "PROJ1": [
            [name: "Project 1 Notifications", url: "https://outlook.office.com/webhook/xxx/IncomingWebhook/yyy/zzz"]
        ],
        "PROJ2": [
            [name: "Project 2 Dev Channel", url: "https://outlook.office.com/webhook/aaa/IncomingWebhook/bbb/ccc"],
            [name: "Project 2 QA Channel", url: "https://outlook.office.com/webhook/ddd/IncomingWebhook/eee/fff"]
        ],
        // Default channel for all other projects (use "*" as key)
        "*": [
            [name: "General Jira Notifications", url: "https://outlook.office.com/webhook/general/IncomingWebhook/xxx/yyy"]
        ]
    ],
    
    // Graph API channel IDs (if using NOTIFICATION_METHOD = "graph_api")
    graph_api: [
        // Format: "projectKey": [[name: "Channel Name", teamId: "xxx", channelId: "yyy"]]
        "PROJ1": [
            [name: "Project 1 Channel", teamId: "team-guid-here", channelId: "channel-id-here"]
        ],
        "*": [
            [name: "Default Channel", teamId: "default-team-guid", channelId: "default-channel-id"]
        ]
    ]
]

// ============================================================================
// GRAPH API CONFIGURATION (only needed if NOTIFICATION_METHOD = "graph_api")
// ============================================================================
def TENANT_ID = "YOUR_AZURE_TENANT_ID"
def CLIENT_ID = "YOUR_AZURE_CLIENT_ID"
def CLIENT_SECRET = "YOUR_AZURE_CLIENT_SECRET"

// ============================================================================
// SCRIPT EXECUTION
// ============================================================================

def log = Logger.getLogger("com.scriptrunner.teams.channel.notification")

// Cast event to IssueEvent
def event = event as IssueEvent
def issue = event.issue
def changeLog = event.changeLog

// Exit early if no changelog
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

// Get project key and find matching channels
def projectKey = issue.projectObject.key
def channels = getChannelsForProject(projectKey, NOTIFICATION_METHOD, CHANNEL_CONFIG)

if (!channels) {
    log.debug("No channels configured for project: ${projectKey}")
    return
}

log.info("Processing channel notifications for issue ${issue.key} to ${channels.size()} channel(s)")

// Get assignee info
def assignee = issue.assignee
def assigneeName = assignee?.displayName ?: "Unassigned"
def previousAssignee = assigneeChange.fromString ?: "Unassigned"

try {
    if (NOTIFICATION_METHOD == "webhook") {
        // Send via Incoming Webhooks
        def cardPayload = buildAdaptiveCard(issue, assigneeName, previousAssignee, JIRA_BASE_URL)
        channels.each { channel ->
            def success = sendWebhookMessage(channel.url, cardPayload, log)
            if (success) {
                log.info("Sent notification to channel '${channel.name}' for issue ${issue.key}")
            } else {
                log.error("Failed to send notification to channel '${channel.name}'")
            }
        }
    } else if (NOTIFICATION_METHOD == "graph_api") {
        // Send via Graph API
        def accessToken = getAzureAccessToken(TENANT_ID, CLIENT_ID, CLIENT_SECRET, log)
        if (!accessToken) {
            log.error("Failed to obtain Azure AD access token")
            return
        }
        
        def htmlContent = buildHtmlMessage(issue, assigneeName, previousAssignee, JIRA_BASE_URL)
        channels.each { channel ->
            def success = sendGraphApiChannelMessage(channel.teamId, channel.channelId, htmlContent, accessToken, log)
            if (success) {
                log.info("Sent notification to channel '${channel.name}' for issue ${issue.key}")
            } else {
                log.error("Failed to send notification to channel '${channel.name}'")
            }
        }
    }
} catch (Exception e) {
    log.error("Error sending channel notifications: ${e.message}", e)
}

// ============================================================================
// HELPER FUNCTIONS
// ============================================================================

/**
 * Gets the list of channels configured for a project.
 * Falls back to "*" (default) if no specific config exists.
 */
def getChannelsForProject(String projectKey, String method, Map config) {
    def methodConfig = config[method]
    if (!methodConfig) return null
    
    // Try project-specific first, then fall back to default
    def channels = methodConfig[projectKey] ?: methodConfig["*"]
    return channels
}

/**
 * Builds an Adaptive Card payload for Incoming Webhooks.
 * Adaptive Cards provide rich formatting in Teams.
 */
def buildAdaptiveCard(issue, String assigneeName, String previousAssignee, String jiraBaseUrl) {
    def issueUrl = "${jiraBaseUrl}/browse/${issue.key}"
    def priorityName = issue.priority?.name ?: "None"
    def projectName = issue.projectObject?.name ?: "Unknown"
    def issueType = issue.issueType?.name ?: "Issue"
    def summary = issue.summary ?: "No summary"
    
    // Determine priority color
    def priorityColor = getPriorityColor(priorityName)
    
    return JsonOutput.toJson([
        type: "message",
        attachments: [
            [
                contentType: "application/vnd.microsoft.card.adaptive",
                contentUrl: null,
                content: [
                    '$schema': "http://adaptivecards.io/schemas/adaptive-card.json",
                    type: "AdaptiveCard",
                    version: "1.4",
                    body: [
                        [
                            type: "TextBlock",
                            size: "Medium",
                            weight: "Bolder",
                            text: "📋 Issue Assigned: ${issue.key}",
                            color: "Accent"
                        ],
                        [
                            type: "TextBlock",
                            text: summary,
                            wrap: true,
                            size: "Default",
                            weight: "Default"
                        ],
                        [
                            type: "FactSet",
                            facts: [
                                [title: "Assignee", value: assigneeName],
                                [title: "Previous", value: previousAssignee],
                                [title: "Type", value: issueType],
                                [title: "Priority", value: priorityName],
                                [title: "Project", value: projectName]
                            ]
                        ]
                    ],
                    actions: [
                        [
                            type: "Action.OpenUrl",
                            title: "View in Jira",
                            url: issueUrl
                        ]
                    ]
                ]
            ]
        ]
    ])
}

/**
 * Returns a color based on priority name.
 */
def getPriorityColor(String priorityName) {
    switch (priorityName?.toLowerCase()) {
        case "highest":
        case "critical":
        case "blocker":
            return "Attention"
        case "high":
            return "Warning"
        case "medium":
        case "normal":
            return "Accent"
        default:
            return "Default"
    }
}

/**
 * Sends a message via Incoming Webhook.
 */
def sendWebhookMessage(String webhookUrl, String payload, Logger log) {
    try {
        def connection = new URL(webhookUrl).openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.connectTimeout = 10000
        connection.readTimeout = 10000
        
        connection.outputStream.withWriter("UTF-8") { writer ->
            writer.write(payload)
        }
        
        def responseCode = connection.responseCode
        if (responseCode in [200, 201, 202]) {
            return true
        } else {
            def errorResponse = connection.errorStream?.text ?: connection.inputStream?.text ?: "Unknown error"
            log.error("Webhook failed: ${responseCode} - ${errorResponse}")
            return false
        }
    } catch (Exception e) {
        log.error("Exception sending webhook: ${e.message}")
        return false
    }
}

/**
 * Builds HTML message content for Graph API.
 */
def buildHtmlMessage(issue, String assigneeName, String previousAssignee, String jiraBaseUrl) {
    def issueUrl = "${jiraBaseUrl}/browse/${issue.key}"
    def priorityName = issue.priority?.name ?: "None"
    def projectName = issue.projectObject?.name ?: "Unknown"
    def issueType = issue.issueType?.name ?: "Issue"
    def summary = escapeHtml(issue.summary ?: "No summary")
    
    return """
        <div style="font-family: Segoe UI, sans-serif; border-left: 4px solid #0078D4; padding-left: 12px;">
            <h3 style="color: #0078D4; margin: 0 0 8px 0;">📋 Issue Assigned: ${issue.key}</h3>
            <p style="margin: 4px 0; font-size: 14px;"><strong>${summary}</strong></p>
            <table style="border-collapse: collapse; margin: 8px 0;">
                <tr><td style="padding: 2px 12px 2px 0; color: #666;">Assignee:</td><td><strong>${assigneeName}</strong></td></tr>
                <tr><td style="padding: 2px 12px 2px 0; color: #666;">Previous:</td><td>${previousAssignee}</td></tr>
                <tr><td style="padding: 2px 12px 2px 0; color: #666;">Type:</td><td>${issueType}</td></tr>
                <tr><td style="padding: 2px 12px 2px 0; color: #666;">Priority:</td><td>${priorityName}</td></tr>
                <tr><td style="padding: 2px 12px 2px 0; color: #666;">Project:</td><td>${projectName}</td></tr>
            </table>
            <p><a href="${issueUrl}" style="background-color: #0078D4; color: white; padding: 6px 12px; text-decoration: none; border-radius: 4px;">View in Jira</a></p>
        </div>
    """.stripIndent().trim()
}

/**
 * Sends a message to a Teams channel via Graph API.
 * Requires: ChannelMessage.Send permission and bot installed in team.
 */
def sendGraphApiChannelMessage(String teamId, String channelId, String htmlContent, String accessToken, Logger log) {
    def messageUrl = "https://graph.microsoft.com/v1.0/teams/${teamId}/channels/${channelId}/messages"
    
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
            log.error("Graph API channel message failed: ${connection.responseCode} - ${errorResponse}")
            return false
        }
    } catch (Exception e) {
        log.error("Exception sending channel message: ${e.message}")
        return false
    }
}

/**
 * Obtains an OAuth 2.0 access token from Azure AD.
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
 * Escapes HTML special characters.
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
