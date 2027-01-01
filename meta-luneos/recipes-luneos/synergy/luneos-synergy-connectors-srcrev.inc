# The luneos-synergy-connectors commit LuneOS builds from. One pin for every recipe that takes
# anything from that repository: the cloud connectors and the music backend through
# luneos-synergy-connectors.inc, the libpurple plug-ins (account templates, validator apps and
# call-service bus files) through recipes-support/pidgin/purple-connectors.inc. Bump it here
# and they all move together.
#
# Pinned deliberately. AUTOREV would make every LuneOS build depend on whatever main happened to
# be that day.
#
# LSC_BRANCH is the branch LSC_SRCREV has to be on. It is normally main; it names a pull request's
# branch only while LuneOS needs that pull request before it is merged. Set it back to main, with
# LSC_SRCREV on the merge, once it is in.
#
# Now: pull request #64 (teams_media asks a meeting for a participant's video, and shows up to four
# of its cameras), four commits on main 5b9c6e4, for purple-teams' meeting join.
LSC_BRANCH = "herrie/teams-meeting-video"
LSC_SRCREV = "ac60de41af65cfe50513bb165b2fb52b49109f07"
