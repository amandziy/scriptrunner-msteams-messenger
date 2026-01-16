# Azure AD App Registration Setup

This document describes how to set up the Azure AD application required for the ScriptRunner Teams notification integration.

## Step 1: Create App Registration

1. Go to [Azure Portal](https://portal.azure.com)
2. Navigate to **Azure Active Directory** > **App registrations**
3. Click **New registration**
4. Configure the application:
   - **Name**: `Jira Teams Notifier` (or your preferred name)
   - **Supported account types**: `Accounts in this organizational directory only`
   - **Redirect URI**: Leave blank (not needed for client credentials flow)
5. Click **Register**

## Step 2: Note Application Details

After registration, note down the following values from the **Overview** page:

| Setting | Description | Example |
|---------|-------------|---------|
| **Application (client) ID** | Unique identifier for your app | `12345678-1234-1234-1234-123456789abc` |
| **Directory (tenant) ID** | Your Azure AD tenant ID | `87654321-4321-4321-4321-cba987654321` |

## Step 3: Create Client Secret

1. In your app registration, go to **Certificates & secrets**
2. Click **New client secret**
3. Add a description: `Jira ScriptRunner Integration`
4. Select expiration period (recommended: 24 months)
5. Click **Add**
6. **IMPORTANT**: Copy the **Value** immediately - it will not be shown again!

## Step 4: Configure API Permissions

1. Go to **API permissions** in your app registration
2. Click **Add a permission**
3. Select **Microsoft Graph**
4. Select **Application permissions** (not Delegated)
5. Add the following permissions:

| Permission | Purpose |
|------------|---------|
| `User.Read.All` | Look up Teams users by email address |
| `Chat.Create` | Create 1:1 chat conversations with users |
| `ChatMessage.Send` | Send messages in chat conversations |

### Adding Each Permission

For each permission above:
1. Click **Add a permission** > **Microsoft Graph** > **Application permissions**
2. Search for the permission name
3. Check the checkbox next to it
4. Click **Add permissions**

## Step 5: Grant Admin Consent

After adding all permissions:

1. Click **Grant admin consent for [Your Organization]**
2. Confirm by clicking **Yes**
3. All permissions should now show a green checkmark under "Status"

![Admin Consent Status](https://learn.microsoft.com/en-us/azure/active-directory/develop/media/quickstart-configure-app-access-web-apis/portal-03-grant-admin-consent.png)

## Step 6: Verify Configuration

Your API permissions should look like this:

| API / Permission Name | Type | Status |
|-----------------------|------|--------|
| Microsoft Graph / User.Read.All | Application | ✓ Granted |
| Microsoft Graph / Chat.Create | Application | ✓ Granted |
| Microsoft Graph / ChatMessage.Send | Application | ✓ Granted |

## Configuration Values Summary

After completing setup, you'll have these values to use in ScriptRunner:

```
TENANT_ID = "your-tenant-id-here"
CLIENT_ID = "your-client-id-here"  
CLIENT_SECRET = "your-client-secret-here"
```

## Security Best Practices

1. **Store secrets securely**: Never commit client secrets to version control
2. **Rotate secrets regularly**: Set calendar reminders before expiration
3. **Use least privilege**: Only request the permissions you need
4. **Monitor usage**: Review Azure AD sign-in logs periodically
5. **Consider Managed Identity**: For Azure-hosted Jira instances

## Troubleshooting

### "Insufficient privileges" Error
- Ensure admin consent was granted for all permissions
- Verify you're using Application permissions, not Delegated

### "Invalid client secret" Error
- Client secret may have expired
- Ensure there are no extra spaces when copying the secret

### "User not found" Error
- Verify the email address exists in Azure AD
- Check that User.Read.All permission is granted

## Next Steps

Once Azure AD is configured, proceed to:
1. Create the ScriptRunner listener script
2. Configure the listener in Jira
