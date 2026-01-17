# Architecture Overview

## System Architecture

```
┌─────────────────────────────────────────────────────────────────────────────────┐
│                              JIRA DATA CENTER                                    │
│  ┌─────────────┐    ┌──────────────────────────────────────────────────────┐   │
│  │   Jira      │    │                  ScriptRunner                         │   │
│  │   Events    │───▶│  ┌────────────────────────────────────────────────┐  │   │
│  │             │    │  │              Event Listeners                    │  │   │
│  │ • Assigned  │    │  │  ┌─────────────────┐  ┌─────────────────────┐  │  │   │
│  │ • Updated   │    │  │  │ Personal Notif. │  │ Channel Notifier    │  │  │   │
│  │ • Created   │    │  │  │ Listener        │  │ Listener            │  │  │   │
│  │ • Commented │    │  │  └────────┬────────┘  └──────────┬──────────┘  │  │   │
│  │ • Transitioned│  │  └───────────┼─────────────────────┼─────────────┘  │   │
│  └─────────────┘    └──────────────┼─────────────────────┼────────────────┘   │
└────────────────────────────────────┼─────────────────────┼────────────────────┘
                                     │                     │
                                     ▼                     ▼
                    ┌────────────────────────────────────────────────────────┐
                    │                   MICROSOFT AZURE                       │
                    │  ┌──────────────────────────────────────────────────┐  │
                    │  │                  Azure AD                         │  │
                    │  │  • OAuth 2.0 Token Endpoint                       │  │
                    │  │  • Client Credentials Flow                        │  │
                    │  └──────────────────────────────────────────────────┘  │
                    │                         │                              │
                    │                         ▼                              │
                    │  ┌──────────────────────────────────────────────────┐  │
                    │  │              Microsoft Graph API                  │  │
                    │  │  • /users          - User lookup by email         │  │
                    │  │  • /chats          - Create/get 1:1 chats         │  │
                    │  │  • /chats/messages - Send personal messages       │  │
                    │  │  • /teams/channels - Post to channels             │  │
                    │  └──────────────────────────────────────────────────┘  │
                    └────────────────────────────────────────────────────────┘
                                     │                     │
                                     ▼                     ▼
                    ┌────────────────────────────────────────────────────────┐
                    │                  MICROSOFT TEAMS                        │
                    │  ┌─────────────────────┐  ┌─────────────────────────┐  │
                    │  │   Personal Chats    │  │   Team Channels         │  │
                    │  │   (1:1 with Bot)    │  │   (Where Bot is added)  │  │
                    │  └─────────────────────┘  └─────────────────────────┘  │
                    └────────────────────────────────────────────────────────┘
```

## Component Details

### 1. Jira Event System

Jira fires events when actions occur on issues:

| Event Type | Trigger | Event Class |
|------------|---------|-------------|
| Issue Created | New issue created | `IssueEvent` (type: `ISSUE_CREATED`) |
| Issue Updated | Any field changed | `IssueEvent` (type: `ISSUE_UPDATED`) |
| Issue Assigned | Assignee changed | `IssueEvent` (detected via changelog) |
| Issue Commented | Comment added | `IssueEvent` (type: `ISSUE_COMMENTED`) |
| Issue Transitioned | Status changed | `IssueEvent` (type: `ISSUE_MOVED`) |
| Issue Deleted | Issue removed | `IssueEvent` (type: `ISSUE_DELETED`) |

### 2. ScriptRunner Listeners

ScriptRunner intercepts Jira events and executes Groovy scripts:

```
Event Flow:
┌──────────┐    ┌─────────────┐    ┌──────────────┐    ┌─────────────┐
│  Jira    │───▶│ ScriptRunner│───▶│  Groovy      │───▶│  External   │
│  Event   │    │  Framework  │    │  Script      │    │  API Call   │
└──────────┘    └─────────────┘    └──────────────┘    └─────────────┘
```

### 3. Authentication Flow

```
┌─────────────┐                    ┌─────────────┐
│ ScriptRunner│                    │  Azure AD   │
│   Script    │                    │             │
└──────┬──────┘                    └──────┬──────┘
       │                                  │
       │  POST /oauth2/v2.0/token         │
       │  (client_id, client_secret)      │
       │─────────────────────────────────▶│
       │                                  │
       │         access_token             │
       │◀─────────────────────────────────│
       │                                  │
       │  GET /users/{email}              │
       │  Authorization: Bearer {token}   │
       │─────────────────────────────────▶│ Microsoft
       │                                  │ Graph API
       │         user.id                  │
       │◀─────────────────────────────────│
       │                                  │
       │  POST /chats                     │
       │─────────────────────────────────▶│
       │                                  │
       │  POST /chats/{id}/messages       │
       │─────────────────────────────────▶│
       │                                  │
```

### 4. Data Flow

```
┌──────────────────────────────────────────────────────────────────┐
│                        DATA MAPPING                               │
├──────────────────────────────────────────────────────────────────┤
│                                                                   │
│  JIRA                           TEAMS                             │
│  ────                           ─────                             │
│  user.emailAddress    ──────▶   Azure AD User (by email)         │
│  issue.key            ──────▶   Message content                  │
│  issue.summary        ──────▶   Message content                  │
│  issue.priority       ──────▶   Message formatting               │
│  project.key          ──────▶   Channel routing (config map)     │
│                                                                   │
└──────────────────────────────────────────────────────────────────┘
```

## Current Scripts

### TeamsNotificationListener.groovy

**Purpose:** Send personal 1:1 messages to assignees

```
Input:  IssueEvent (assignee change)
Output: Teams personal message to new assignee

Flow:
1. Detect assignee change in changelog
2. Get assignee email from Jira
3. Obtain OAuth token from Azure AD
4. Lookup Teams user by email
5. Create/get 1:1 chat
6. Send formatted message
```

### TeamsChannelNotificationListener.groovy

**Purpose:** Post notifications to configured Teams channels

```
Input:  IssueEvent (assignee change)
Output: Teams channel message(s)

Flow:
1. Detect assignee change in changelog
2. Get project key
3. Lookup channels from config map
4. Send via Webhook or Graph API
```

## Configuration Architecture

```
┌─────────────────────────────────────────────────────────────────┐
│                    CONFIGURATION LAYERS                          │
├─────────────────────────────────────────────────────────────────┤
│                                                                  │
│  Layer 1: Script Constants (in-script)                          │
│  ┌────────────────────────────────────────────────────────────┐ │
│  │  TENANT_ID, CLIENT_ID, CLIENT_SECRET, JIRA_BASE_URL        │ │
│  └────────────────────────────────────────────────────────────┘ │
│                                                                  │
│  Layer 2: Channel Configuration (in-script)                     │
│  ┌────────────────────────────────────────────────────────────┐ │
│  │  CHANNEL_CONFIG = [ project → channels mapping ]           │ │
│  └────────────────────────────────────────────────────────────┘ │
│                                                                  │
│  Layer 3: ScriptRunner Script Variables (recommended)           │
│  ┌────────────────────────────────────────────────────────────┐ │
│  │  Externalized secrets via @ScriptVariable annotation       │ │
│  └────────────────────────────────────────────────────────────┘ │
│                                                                  │
└─────────────────────────────────────────────────────────────────┘
```

## Security Architecture

```
┌─────────────────────────────────────────────────────────────────┐
│                    SECURITY BOUNDARIES                           │
├─────────────────────────────────────────────────────────────────┤
│                                                                  │
│  ┌─────────────────┐         ┌─────────────────┐                │
│  │   Jira DC       │         │   Azure AD      │                │
│  │   (Internal)    │◀───────▶│   (External)    │                │
│  │                 │  HTTPS  │                 │                │
│  │  • Bot user     │         │  • App regist.  │                │
│  │  • Issue access │         │  • Client creds │                │
│  └─────────────────┘         └─────────────────┘                │
│                                      │                           │
│                                      ▼                           │
│                              ┌─────────────────┐                │
│                              │  Graph API      │                │
│                              │  (External)     │                │
│                              │                 │                │
│                              │  • User lookup  │                │
│                              │  • Chat create  │                │
│                              │  • Message send │                │
│                              └─────────────────┘                │
│                                                                  │
│  Credentials:                                                    │
│  • Azure Client Secret → stored in script or ScriptRunner vars  │
│  • Webhook URLs → stored in script config                       │
│  • OAuth tokens → obtained at runtime, not persisted            │
│                                                                  │
└─────────────────────────────────────────────────────────────────┘
```

## Error Handling Flow

```
┌──────────────┐     ┌──────────────┐     ┌──────────────┐
│   Event      │────▶│   Validate   │────▶│   Process    │
│   Received   │     │   Input      │     │   Request    │
└──────────────┘     └──────┬───────┘     └──────┬───────┘
                           │                     │
                     ┌─────▼─────┐         ┌─────▼─────┐
                     │  Invalid  │         │  API      │
                     │  (skip)   │         │  Error    │
                     └───────────┘         └─────┬─────┘
                                                 │
                                           ┌─────▼─────┐
                                           │   Log     │
                                           │   Error   │
                                           └───────────┘
```
