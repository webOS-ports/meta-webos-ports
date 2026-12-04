# The webOS-ports/preware commit LuneOS builds from. One pin for both recipes that take something
# from that repository: com.palm.app.preware2 (the app) and org.webosports.service.ipkg (its
# oe-service/ directory). The app calls the service, so they move together: bump it here.
#
# PREWARE_BRANCH is the branch PREWARE_SRCREV has to be on. It is normally webOS-ports/webOS-OSE;
# it names a pull request's branch only while LuneOS needs that pull request before it is merged.
# Set it back, with PREWARE_SRCREV on the merge, once it is in.
#
# 57c1f6a6 is on herrie/preware2-confined-scripts (preware PR #64, stacked on PR #63
# herrie/pr61-review-fixes), not yet merged into webOS-ports/webOS-OSE; back to that branch once both are.
PREWARE_BRANCH = "herrie/preware2-confined-scripts"
PREWARE_SRCREV = "57c1f6a63d00c20ffd39ae2669e543239dcac757"
