# Cross-Page Navigation Capability

## Purpose

TBD — enables a screen inside one pager page to request navigation to content owned by another pager page, keeping the bottom-nav indicator in sync and providing a return path.

## Requirements

### Requirement: Main pager supports cross-page navigation requests

The main pager component MUST provide a mechanism by which a screen inside one pager page can request navigation to content owned by another pager page. Handling such a request MUST: (1) switch the selected pager page to the target page using the same logic as bottom-nav selection (so `activePageIndex` and the bottom navigation indicator stay consistent), and (2) deliver the request payload to the target page's host component. Delivery MUST be buffered when the target page's host component does not exist yet, and MUST be performed exactly once when the host becomes available.

#### Scenario: Target page host already exists

- **WHEN** a cross-page navigation request is issued
- **AND** the target page's host component has already been created
- **THEN** the pager selects the target page
- **AND** the request payload is delivered to the existing host component

#### Scenario: Target page host does not exist yet

- **WHEN** a cross-page navigation request is issued
- **AND** the target page's host component has not been created yet
- **THEN** the pager selects the target page
- **AND** the request payload is buffered
- **AND** the payload is delivered to the host component when it is created

#### Scenario: Bottom navigation stays in sync

- **WHEN** a cross-page navigation request switches the selected page
- **THEN** the pager's active page index is updated
- **AND** the bottom navigation bar highlights the target page's tab

### Requirement: Cross-page requests are scoped to the pager instance

The delivery mechanism MUST be owned by the main pager component instance and passed to page hosts as constructor parameters via Koin `parametersOf`, following the existing `@InjectedParam` convention. It MUST NOT be a global singleton. Pending (undelivered) requests MAY be lost on process death; delivered requests MUST NOT be re-delivered on component recreation.

#### Scenario: No global event bus

- **WHEN** the cross-page navigation mechanism is inspected
- **THEN** the request channel is created and owned by the main pager component
- **AND** page hosts receive it as a constructor parameter, not from a shared Koin singleton

#### Scenario: No redelivery after recreation

- **WHEN** a cross-page request has been delivered to the target host
- **AND** the target host component is later recreated (e.g., after configuration change)
- **THEN** the previously delivered request is NOT delivered again

### Requirement: Cross-page requests carry a return path

A cross-page navigation request MUST include the source page index, captured before the pager switches pages. While content opened via such a request is shown, pressing back (UI back arrow or hardware/gesture back) MUST close the opened panel and select the source page in the pager. If a deeper panel (e.g., media details) is open on top, back MUST close that panel first; the return path applies to the next back. Once the user navigates within the target page itself (e.g., selects a different artist in the target page's own list), the return path MUST be forgotten and back MUST behave as normal in-page navigation.

#### Scenario: Back returns to the source page

- **WHEN** an artist page was opened in Favorites via a cross-page request from New Releases
- **AND** the user presses back
- **THEN** the artist's panel closes
- **AND** the pager selects the New Releases page
- **AND** the bottom navigation indicator highlights the source page's tab

#### Scenario: Deeper panel closes first

- **WHEN** an artist page was opened via a cross-page request
- **AND** the user opened the media details panel on top of it
- **AND** the user presses back
- **THEN** only the media details panel closes
- **AND** the pager remains on the Favorites page
- **AND** the next back press takes the return path to the source page

#### Scenario: Return path forgotten after in-page navigation

- **WHEN** an artist page was opened via a cross-page request
- **AND** the user then selects a different artist directly in the Favorites list
- **AND** the user presses back
- **THEN** the artist's panel closes
- **AND** the pager remains on the Favorites page

### Requirement: Externally opened content is reflected in the target page's own state

When a cross-page request opens an artist page in Favorites, the Favorites main panel MUST mark that artist as selected, producing the same visual state as if the artist had been tapped in the list. This MUST NOT trigger a second navigation.

#### Scenario: Artist highlighted in the main panel

- **WHEN** an artist page is opened via a cross-page request
- **AND** the Favorites main panel is visible alongside (wide-screen layout) or after returning to it
- **THEN** the opened artist is rendered with the selected visual state in the list

#### Scenario: No duplicate navigation

- **WHEN** the main panel applies the external selection
- **THEN** the details panel navigation state is unchanged by the selection update
- **AND** exactly one artist panel is shown
