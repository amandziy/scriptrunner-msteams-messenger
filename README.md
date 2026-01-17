# Jira-to-Teams Assignment Notifier

ScriptRunner listeners for Jira Data Center that send Microsoft Teams notifications when Jira issues are assigned.

## Notification Options

| Script | Notification Type | Use Case |
|--------|-------------------|----------|
| `TeamsNotificationListener.groovy` | Personal 1:1 messages | Notify individual assignees directly |
| `TeamsChannelNotificationListener.groovy` | Channel messages | Notify team channels |

## Architecture

### Personal Notifications (1:1)

```
┌─────────────────┐    ┌──────────────────┐    ┌─────────────────┐    ┌─────────────────┐
│   Jira DC       │───▶│  ScriptRunner    │───▶│  MS Graph API   │───▶│  MS Teams       │
│  (Issue Assign) │    │  (Listener)      │    │  (Azure AD)     │    │  (Personal Msg) │
└─────────────────┘    └──────────────────┘    └─────────────────┘    └─────────────────┘
```

### Channel Notifications

```
┌─────────────────┐    ┌──────────────────┐    ┌─────────────────┐    ┌─────────────────┐
│   Jira DC       │───▶│  ScriptRunner    │───▶│  Webhook or     │───▶│  Teams Channel  │
│  (Issue Assign) │    │  (Listener)      │    │  Graph API      │    │  (Team Post)    │
└─────────────────┘    └──────────────────┘    └─────────────────┘    └─────────────────┘
```

## Features

### Personal Notifications
- Real-time notifications on assignment
- Personal (1:1) Teams messages to assignee
- Rich HTML formatting with issue details
- Email-based user mapping (Jira ↔ Azure AD)

### Channel Notifications
- Post to Teams channels where bot is added
- Configurable channel list per Jira project
- Support for Incoming Webhooks (simple) or Graph API (advanced)
- Adaptive Card formatting with action buttons
- Route different projects to different channels

## Project Structure

```
teams_bot/
├── README.md
├── pom.xml                                      # Maven dependencies
├── scripts/
│   ├── TeamsNotificationListener.groovy         # Personal 1:1 notifications
│   └── TeamsChannelNotificationListener.groovy  # Channel notifications
└── docs/
    ├── azure-setup.md                           # Azure AD configuration
    ├── scriptrunner-configuration.md            # ScriptRunner setup
    ├── channel-setup.md                         # Channel configuration guide
    ├── architecture-overview.md                 # System architecture diagrams
    └── roadmap.md                               # Future plans & limitations
```

## Quick Start

### Option A: Personal Notifications (1:1 Messages)

#### 1. Azure AD Setup

Create an Azure AD app registration with these Graph API permissions:
- `User.Read.All` (Application)
- `Chat.Create` (Application)
- `ChatMessage.Send` (Application)

See [docs/azure-setup.md](docs/azure-setup.md) for detailed instructions.

#### 2. Configure Script

Edit `scripts/TeamsNotificationListener.groovy` and update:

```groovy
def TENANT_ID = "your-tenant-id"
def CLIENT_ID = "your-client-id"
def CLIENT_SECRET = "your-client-secret"
def JIRA_BASE_URL = "https://your-jira.company.com"
```

#### 3. Deploy to ScriptRunner

1. Go to Jira Admin → Manage apps → ScriptRunner → Script Listeners
2. Create a new Custom Listener
3. Select "Issue Updated" event
4. Paste the script contents
5. Save and enable

---

### Option B: Channel Notifications

#### 1. Create Incoming Webhooks (Recommended)

For each Teams channel:
1. Open Teams → Channel → **⋯** → **Connectors**
2. Add **Incoming Webhook**
3. Copy the webhook URL

#### 2. Configure Channel List

Edit `scripts/TeamsChannelNotificationListener.groovy`:

```groovy
def NOTIFICATION_METHOD = "webhook"

def CHANNEL_CONFIG = [
    webhook: [
        "PROJ1": [
            [name: "Project 1 Channel", url: "https://outlook.office.com/webhook/..."]
        ],
        "*": [
            [name: "Default Channel", url: "https://outlook.office.com/webhook/..."]
        ]
    ]
]
```

#### 3. Deploy to ScriptRunner

Same as personal notifications - create a listener with the channel script.

See [docs/channel-setup.md](docs/channel-setup.md) for detailed instructions.

---

See [docs/scriptrunner-configuration.md](docs/scriptrunner-setup.md) for general ScriptRunner setup.

## Requirements

| Component | Requirement |
|-----------|-------------|
| Jira | Data Center 8.x+ |
| ScriptRunner | 6.x+ for Jira |
| Azure AD | App registration with admin consent |
| Network | Outbound HTTPS to Microsoft Graph API |

## Sample Notification

When an issue is assigned, the user receives a Teams message like:

> **📋 Jira Issue Assigned to You**
> 
> | Field | Value |
> |-------|-------|
> | Issue | [PROJ-123](link) |
> | Summary | Fix login button styling |
> | Type | Bug |
> | Priority | High |
> | Project | Web Application |
> | Reporter | John Smith |
>
> [View Issue in Jira]

## Troubleshooting

| Issue | Solution |
|-------|----------|
| No notification sent | Check ScriptRunner execution logs |
| "Token request failed" | Verify Azure AD credentials |
| "User not found" | Ensure emails match between Jira and Azure AD |
| "Chat creation failed" | Verify Chat.Create permission has admin consent |

## Security Notes

- Store Azure credentials securely (use ScriptRunner Script Variables)
- Rotate client secrets before expiration
- Use least-privilege permissions
- Review listener logs periodically

## Documentation

| Document | Description |
|----------|-------------|
| [Architecture Overview](docs/architecture-overview.md) | System architecture, data flow diagrams, component details |
| [Roadmap](docs/roadmap.md) | Future enhancements, nice-to-haves, obstacles & limitations |
| [Azure Setup](docs/azure-setup.md) | Azure AD app registration guide |
| [ScriptRunner Config](docs/scriptrunner-setup.md) | Jira listener configuration |
| [Channel Setup](docs/channel-setup.md) | Teams channel webhook configuration |

## License

Internal use only. Customize as needed for your organization.
