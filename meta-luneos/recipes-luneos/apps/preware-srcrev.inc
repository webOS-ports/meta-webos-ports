# The webOS-ports/preware commit LuneOS builds from. One pin for both recipes that take something
# from that repository: com.palm.app.preware2 (the app) and org.webosports.service.ipkg (its
# oe-service/ directory). The app calls the service, so they move together: bump it here.
#
# PREWARE_BRANCH is the branch PREWARE_SRCREV has to be on. It is normally webOS-ports/webOS-OSE;
# it names a pull request's branch only while LuneOS needs that pull request before it is merged.
# Set it back, with PREWARE_SRCREV on the merge, once it is in.
#
PREWARE_BRANCH = "webOS-ports/webOS-OSE"
PREWARE_SRCREV = "26845eeb8f097911bd4b0a29f28bf11654e0c91d"
