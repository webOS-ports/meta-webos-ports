SUMMARY = "Google Drive connector for Synergy DOCUMENTS"
DESCRIPTION = "Google Drive account type (OAuth2 + PKCE, through the user's own Google client) and its com.palm.service.gdrive service. Documents only: Google Photos cannot be reached without the interactive Picker."

require cloud-synergy-connector.inc

# The connector directory is google/; the service and template keep their gdrive names.
CLOUD_CONNECTOR = "google"
CLOUD_SERVICE = "com.palm.service.gdrive"
CLOUD_TEMPLATE = "com.palm.gdrive"
CLOUD_ACCOUNT_DIR = "account"
# config.js names its placeholders after the service, not the directory.
CLOUD_SECRET_NAME = "GDRIVE"
# Each user signs in through a Google client of their own (Google caps an unverified app with the
# restricted drive scope at 100 users); GDRIVE_CLIENT_ID/_SECRET, when set, are a fallback.
CLOUD_USER_CLIENT = "1"
