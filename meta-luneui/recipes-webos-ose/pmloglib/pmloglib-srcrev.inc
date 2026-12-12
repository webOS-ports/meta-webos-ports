# The webOS-ports/pmloglib commit LuneOS builds from. One pin for both recipes that build from
# that repository: pmloglib (the public library) and pmloglib-private (its private interface,
# the same tree built with -DBUILD_PRIVATE=ON). They have to match, so bump them here.
#
# PMLOGLIB_BRANCH is the branch PMLOGLIB_SRCREV has to be on. It is normally webOS-ports/webOS-OSE;
# it names a pull request's branch only while LuneOS needs that pull request before it is merged.
# Set it back, with PMLOGLIB_SRCREV on the merge, once it is in.
#
PV = "3.3.0-13+git"
PMLOGLIB_BRANCH = "webOS-ports/webOS-OSE"
PMLOGLIB_SRCREV = "141997e5f72e1188c6a90191b1a7b2f4583802c5"
