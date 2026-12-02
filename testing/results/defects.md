# Defects found

| # | Defect | Requirement | Found by (technique) | Test | Fixed in |
|---|---|---|---|---|---|
| D1 | Archived manifest left in S3 when pricing fails after archiving (e.g. a tariff with no baseFee) | R8 | Fault injection (T1); suspected from code reading | `ShipmentRegistrationServiceTest.failureWhilePricingRemovesTheArchivedManifest` | `edf9c5f` (red) → `2341f76` (green) |