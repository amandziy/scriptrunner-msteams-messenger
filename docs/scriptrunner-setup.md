# ScriptRunner Listener Configuration Guide

This guide walks you through configuring the Teams notification listener in Jira Data Center.

## Prerequisites

Before proceeding, ensure you have:

1. ✅ [Azure AD App Registration](azure-setup.md) completed
2. ✅ ScriptRunner for Jira DC installed and licensed
3. ✅ Jira administrator access
4. ✅ The `TeamsNotificationListener.groovy` script ready

## Step 1: Access ScriptRunner Listeners

1. Log in to Jira as an administrator
2. Navigate to: **⚙️ Jira Administration** (gear icon)
3. Go to: **Manage apps** > **ScriptRunner** > **Script Listeners**

## Step 2: Create New Listener

1. Click **Create Listener** or **+ Add**
2. Select **Custom Listener**

## Step 3: Configure Listener Settings

### Basic Settings

| Setting | Value |
|---------|-------|
| **Name** | `Teams Assignment Notification` |
| **Description** | `Sends Teams message when issues are assigned` |
| **Events** | Select **Issue Updated** |

### Event Selection

You have two options:

**Option A: Issue Updated Event (Recommended)**
- Select: `Issue Updated`
- The script will filter for assignee changes internally
- This catches all assignment scenarios

**Option B: Issue Assigned Event**
- Select: `Issue Assigned`
- More specific but may miss some edge cases

### Project Filter (Optional)

To limit notifications to specific projects:

1. Under **Project(s)**, click **Select Projects**
2. Choose the projects that should trigger notifications
3. Leave blank to apply to all projects

### Condition (Optional)

Add JQL-like conditions to further filter:

```groovy
// Example: Only for high priority issues
issue.priority?.name in ['Critical', 'High', 'Highest']
```

## Step 4: Add the Script

1. In the **Script** section, select **Inline Script**
2. Copy the entire contents of `TeamsNotificationListener.groovy`
3. Paste into the script editor

## Step 5: Update Configuration Variables

In the script, locate the configuration section and update:

```groovy
// ============================================================================
// CONFIGURATION - Update these values with your Azure AD credentials
// ============================================================================

def TENANT_ID = "YOUR_AZURE_TENANT_ID"      // e.g., "12345678-1234-1234-1234-123456789abc"
def CLIENT_ID = "YOUR_AZURE_CLIENT_ID"       // e.g., "abcdef12-3456-7890-abcd-ef1234567890"
def CLIENT_SECRET = "YOUR_AZURE_CLIENT_SECRET"  // Your client secret value
def JIRA_BASE_URL = "https://your-jira-instance.com"  // e.g., "https://jira.company.com"
```

## Step 6: Save and Enable

1. Click **Add** or **Save**
2. Ensure the listener is **Enabled** (toggle should be on)

## Step 7: Test the Configuration

### Test in ScriptRunner Console (Recommended First)

1. Go to: **ScriptRunner** > **Script Console**
2. Run a test snippet:

```groovy
import com.atlassian.jira.component.ComponentAccessor

def issueManager = ComponentAccessor.issueManager
def testIssue = issueManager.getIssueByCurrentKey("TEST-123") // Use a real issue key

log.info("Issue found: ${testIssue?.key}")
log.info("Assignee: ${testIssue?.assignee?.emailAddress}")
```

### Live Test

1. Find or create a test issue
2. Assign it to a user whose email exists in both Jira and Azure AD
3. Check if the user receives a Teams message

## Viewing Logs

### ScriptRunner Logs

1. Go to: **ScriptRunner** > **Script Listeners**
2. Click on your listener
3. Click **View executions** or check the execution history

### Jira Application Logs

Look for entries with logger: `com.scriptrunner.teams.notification`

```bash
# On the Jira server:
tail -f /var/atlassian/application-data/jira/log/atlassian-jira.log | grep "teams.notification"
```

## Troubleshooting

### No Teams Message Received

| Symptom | Possible Cause | Solution |
|---------|----------------|----------|
| Script not triggering | Wrong event selected | Verify "Issue Updated" is selected |
| "Access token failed" in logs | Invalid Azure credentials | Check TENANT_ID, CLIENT_ID, CLIENT_SECRET |
| "User not found" in logs | Email mismatch | Verify Jira email matches Azure AD email |
| "Failed to create chat" | Missing permissions | Check Chat.Create permission in Azure |
| "Failed to send message" | Missing permissions | Check ChatMessage.Send permission in Azure |

### Script Errors

1. Check the ScriptRunner **Script Listeners** execution log
2. Look for stack traces and error messages
3. Test individual functions in the Script Console

### Network Issues

If Jira can't reach Microsoft Graph API:

1. Verify outbound HTTPS (port 443) is allowed
2. Check if a proxy is required
3. Test connectivity:

```groovy
// Test in Script Console
def url = new URL("https://graph.microsoft.com/v1.0/")
def connection = url.openConnection()
log.info("Response code: ${connection.responseCode}")
```

## Security Best Practices

### Use Script Variables for Secrets

Instead of hardcoding credentials, use ScriptRunner's Script Variables:

1. Go to: **ScriptRunner** > **Script Variables**
2. Add variables:
   - `TEAMS_TENANT_ID`
   - `TEAMS_CLIENT_ID`
   - `TEAMS_CLIENT_SECRET`

3. Reference in script:
```groovy
import com.onresolve.scriptrunner.parameters.annotation.ScriptVariable

@ScriptVariable(name = "TEAMS_TENANT_ID")
String tenantId

@ScriptVariable(name = "TEAMS_CLIENT_ID")  
String clientId

@ScriptVariable(name = "TEAMS_CLIENT_SECRET")
String clientSecret
```

### Restrict Listener Execution

Consider limiting the listener to specific:
- Projects (production projects only)
- Issue types (exclude sub-tasks)
- User groups (only notify internal users)

## Performance Considerations

### Rate Limits

Microsoft Graph API has rate limits:
- ~10,000 requests per 10 minutes per app

For high-volume Jira instances, consider:
- Batching notifications
- Implementing a queue system
- Caching OAuth tokens

### Token Caching

The current script requests a new token for each notification. For production:

```groovy
// Simple token caching example
import java.util.concurrent.ConcurrentHashMap

@Field static tokenCache = new ConcurrentHashMap()
@Field static tokenExpiry = new ConcurrentHashMap()

def getCachedToken(tenantId, clientId, clientSecret) {
    def cacheKey = "${tenantId}:${clientId}"
    def expiry = tokenExpiry.get(cacheKey) ?: 0
    
    if (System.currentTimeMillis() < expiry) {
        return tokenCache.get(cacheKey)
    }
    
    def token = getAzureAccessToken(tenantId, clientId, clientSecret, log)
    if (token) {
        tokenCache.put(cacheKey, token)
        tokenExpiry.put(cacheKey, System.currentTimeMillis() + 3500000) // ~58 minutes
    }
    return token
}
```

## Maintenance

### Regular Tasks

| Task | Frequency | Action |
|------|-----------|--------|
| Review logs | Weekly | Check for errors or unusual patterns |
| Test notifications | Monthly | Verify system still works end-to-end |
| Rotate client secret | Before expiry | Update in Azure AD and ScriptRunner |
| Review permissions | Quarterly | Ensure minimal required permissions |

### Updating the Script

1. Make changes in a test environment first
2. Disable the listener before updating
3. Apply changes and re-enable
4. Test with a non-critical issue

## Support

For issues with:
- **ScriptRunner**: [Adaptavist Support](https://www.adaptavist.com/support)
- **Microsoft Graph API**: [Microsoft Graph Documentation](https://learn.microsoft.com/en-us/graph/)
- **Azure AD**: [Azure Support](https://azure.microsoft.com/en-us/support/)
