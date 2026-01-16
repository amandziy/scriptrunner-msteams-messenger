# Teams Channel Notification Setup

This guide explains how to configure Teams channel notifications for Jira issue assignments.

## Overview

Two notification methods are supported:

| Method | Setup Complexity | Features | Best For |
|--------|------------------|----------|----------|
| **Incoming Webhooks** | Easy | Post to channels, Adaptive Cards | Simple notifications |
| **Graph API** | Complex | Full API access, threading | Advanced scenarios |

---

## Method 1: Incoming Webhooks (Recommended)

Incoming Webhooks are the simplest way to post messages to Teams channels.

### Step 1: Create a Webhook for Each Channel

For each channel you want to notify:

1. Open **Microsoft Teams**
2. Navigate to the channel you want to configure
3. Click the **⋯** (More options) next to the channel name
4. Select **Connectors** (or **Manage channel** > **Connectors**)
5. Find **Incoming Webhook** and click **Configure**
6. Enter a name: `Jira Notifications`
7. Optionally upload a custom icon
8. Click **Create**
9. **Copy the webhook URL** - you'll need this!

### Step 2: Configure the Channel List

In `TeamsChannelNotificationListener.groovy`, update the `CHANNEL_CONFIG` section:

```groovy
def CHANNEL_CONFIG = [
    webhook: [
        // Project ALPHA notifications go to Dev channel
        "ALPHA": [
            [name: "Alpha Dev Channel", url: "https://outlook.office.com/webhook/abc123/IncomingWebhook/def456/ghi789"]
        ],
        
        // Project BETA notifications go to multiple channels
        "BETA": [
            [name: "Beta Dev", url: "https://outlook.office.com/webhook/..."],
            [name: "Beta QA", url: "https://outlook.office.com/webhook/..."]
        ],
        
        // All other projects go to general channel
        "*": [
            [name: "General Notifications", url: "https://outlook.office.com/webhook/..."]
        ]
    ],
    // ... graph_api config (not used with webhook method)
]
```

### Step 3: Set Notification Method

```groovy
def NOTIFICATION_METHOD = "webhook"
```

---

## Method 2: Graph API

Use Graph API when you need more control or your organization restricts webhooks.

### Prerequisites

Your Azure AD app needs additional permissions:
- `ChannelMessage.Send` (Application permission)
- Bot must be **installed in each team** you want to message

### Step 1: Get Team and Channel IDs

#### Option A: Using Teams Web App

1. Open Teams in a web browser
2. Navigate to the channel
3. Look at the URL:
   ```
   https://teams.microsoft.com/l/channel/19%3Axxx%40thread.tacv2/General?groupId=abc-123&tenantId=...
   ```
4. Extract:
   - **Team ID** = `groupId` parameter = `abc-123`
   - **Channel ID** = URL-decoded channel part = `19:xxx@thread.tacv2`

#### Option B: Using Graph Explorer

1. Go to [Graph Explorer](https://developer.microsoft.com/en-us/graph/graph-explorer)
2. Sign in with your Microsoft account
3. Query your teams:
   ```
   GET https://graph.microsoft.com/v1.0/me/joinedTeams
   ```
4. Query channels in a team:
   ```
   GET https://graph.microsoft.com/v1.0/teams/{team-id}/channels
   ```

### Step 2: Install Bot in Team

For Graph API channel messaging, the bot must be installed:

1. Go to **Teams Admin Center** or
2. In Teams, go to the team > **Manage team** > **Apps** > Add your bot app

### Step 3: Configure the Channel List

```groovy
def CHANNEL_CONFIG = [
    // ... webhook config (not used with graph_api method)
    
    graph_api: [
        "PROJ1": [
            [
                name: "Project 1 Channel",
                teamId: "12345678-1234-1234-1234-123456789abc",
                channelId: "19:abcdef123456@thread.tacv2"
            ]
        ],
        "*": [
            [
                name: "Default Channel",
                teamId: "87654321-4321-4321-4321-cba987654321",
                channelId: "19:general123456@thread.tacv2"
            ]
        ]
    ]
]
```

### Step 4: Set Notification Method

```groovy
def NOTIFICATION_METHOD = "graph_api"
```

---

## Channel Configuration Reference

### Structure

```groovy
def CHANNEL_CONFIG = [
    webhook: [
        "PROJECT_KEY": [
            [name: "Channel Name", url: "webhook-url"],
            // ... more channels
        ],
        "*": [/* default channels */]
    ],
    graph_api: [
        "PROJECT_KEY": [
            [name: "Channel Name", teamId: "team-guid", channelId: "channel-id"],
            // ... more channels
        ],
        "*": [/* default channels */]
    ]
]
```

### Special Keys

| Key | Purpose |
|-----|---------|
| `"PROJECT_KEY"` | Notifications for specific Jira project |
| `"*"` | Default/fallback for unmatched projects |

### Multiple Channels Per Project

Send to multiple channels by adding more entries:

```groovy
"MYPROJ": [
    [name: "Dev Team", url: "https://..."],
    [name: "QA Team", url: "https://..."],
    [name: "Management", url: "https://..."]
]
```

### Project Groups

Route multiple projects to the same channel:

```groovy
// Define channel once
def devChannel = [name: "Dev Channel", url: "https://..."]

def CHANNEL_CONFIG = [
    webhook: [
        "PROJ1": [devChannel],
        "PROJ2": [devChannel],
        "PROJ3": [devChannel],
        "*": [/* other channel */]
    ]
]
```

---

## Managing Your Channel List

### Best Practices

1. **Use descriptive names** - Makes logs easier to read
2. **Group by team/department** - Organize logically
3. **Document webhook URLs** - Keep a separate secure record
4. **Test each channel** - Verify webhooks work before production

### Maintaining the List

When adding new channels:

1. Create webhook in Teams (or get team/channel IDs)
2. Add entry to `CHANNEL_CONFIG`
3. Save and test with a non-critical issue

When removing channels:

1. Remove entry from `CHANNEL_CONFIG`
2. Optionally delete webhook in Teams

### Example: Full Configuration

```groovy
def CHANNEL_CONFIG = [
    webhook: [
        // Engineering projects
        "WEB": [
            [name: "Web Team Alerts", url: "https://outlook.office.com/webhook/web-team/..."]
        ],
        "API": [
            [name: "API Team Alerts", url: "https://outlook.office.com/webhook/api-team/..."]
        ],
        "MOBILE": [
            [name: "Mobile Dev", url: "https://outlook.office.com/webhook/mobile/..."],
            [name: "Mobile QA", url: "https://outlook.office.com/webhook/mobile-qa/..."]
        ],
        
        // Support projects go to support channel
        "SUPPORT": [
            [name: "Support Queue", url: "https://outlook.office.com/webhook/support/..."]
        ],
        "HELPDESK": [
            [name: "Support Queue", url: "https://outlook.office.com/webhook/support/..."]  // Same channel
        ],
        
        // Everything else goes to general
        "*": [
            [name: "General Jira Notifications", url: "https://outlook.office.com/webhook/general/..."]
        ]
    ],
    graph_api: [:] // Not used when NOTIFICATION_METHOD = "webhook"
]
```

---

## Troubleshooting

### Webhook Issues

| Problem | Solution |
|---------|----------|
| "Webhook URL expired" | Recreate webhook in Teams |
| "401 Unauthorized" | Check URL is complete and correct |
| "Connector disabled" | Re-enable in Teams channel settings |

### Graph API Issues

| Problem | Solution |
|---------|----------|
| "Forbidden" | Bot not installed in team, or missing permissions |
| "Not Found" | Invalid team or channel ID |
| "Unauthorized" | Check Azure AD credentials |

### General

| Problem | Solution |
|---------|----------|
| No notifications | Check project key matches config exactly |
| Wrong channel | Verify project-to-channel mapping |
| Duplicate messages | Check for multiple listeners configured |

---

## Security Notes

1. **Webhook URLs are secrets** - Treat them like passwords
2. **Don't commit URLs to version control** - Use ScriptRunner variables
3. **Rotate compromised webhooks** - Delete and recreate if exposed
4. **Limit channel access** - Only notify relevant teams
