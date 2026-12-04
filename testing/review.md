# Code review

I reviewed the main service, client and repository classes against this checklist: 
error handling, clean-up after failures, concurrency, input limits, logging, unused code, leaked error details, and health reporting. 

Where possible, each finding was confirmed by a test.

Limitation: I reviewed my own code.

| ID | Finding | Confirmed by | Status |
|---|---|---|---|
| F1 | Archived manifest left in S3 when pricing fails | T1 | Fixed (2341f76) |
| F2 | Simultaneous requests with the same manifestNo all registered | T2 | Fixed for one instance (f3b2c97) |
| F3 | Tariff failures logged without their cause | Q1 tests | Fixed (38ff50b) |
| F4 | A tariff with a missing field fails the whole registration (500) | T1 log | Open |
| F5 | Delete removes DynamoDB first; an S3 failure leaves the object behind | Code reading | Open |
| F6 | No upper limit on weight or number of parcels | T8, T5 | Open |
| F7 | Health endpoint says UP even when dependencies are down | Code reading | Open |
| F8 | The D2 fix's lock is held during tariff calls | Code reading | Open (accepted trade-off) |
| F9 | Unused S3 import in two classes | Code reading | Open |

9 findings: 3 fixed, 6 open.