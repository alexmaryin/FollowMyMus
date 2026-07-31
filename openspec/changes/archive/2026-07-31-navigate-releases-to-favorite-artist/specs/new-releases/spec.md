## MODIFIED Requirements

### Requirement: New releases are grouped by artist with in-line headers

The system MUST group the list of new releases by artist using the `PagingData<T>.groupedBy` extension, with a group key that carries both the artist's MusicBrainz id and name. Headers MUST be rendered in-line (non-sticky), matching the existing per-artist releases panel. Each artist group MUST show the artist name as the header. Headers MUST be tappable; a tap MUST identify the artist by both id and name.

#### Scenario: Releases span multiple artists

- **WHEN** the loaded releases include items from three different artists
- **THEN** the list shows three artist-name headers, each followed by their release-groups
- **AND** the headers are in-line with the rest of the list (they scroll with the content)

#### Scenario: Two artists share a name

- **WHEN** the loaded releases include items from two different artists with the same display name
- **THEN** each artist gets its own header with a unique list key
- **AND** tapping either header identifies the correct artist by id

## ADDED Requirements

### Requirement: Tap on an artist header opens the artist's page in Favorites

The system MUST navigate to the tapped artist's page when the user taps an artist group header on the New Releases list. The navigation MUST switch the main pager to the Favorites page and open that artist's releases panel via the existing `FavoritesHostAction.ShowReleases` mechanism. The bottom navigation indicator MUST reflect the Favorites page after the switch. The navigation MUST work whether or not the Favorites page has been opened before in the current session.

#### Scenario: User taps an artist header

- **WHEN** the user taps an artist group header in the New Releases list
- **THEN** the main pager switches to the Favorites page
- **AND** the tapped artist's releases panel opens with the artist's releases
- **AND** the bottom navigation bar highlights the Favorites tab

#### Scenario: Favorites page was never opened in this session

- **WHEN** the user taps an artist group header
- **AND** the Favorites page component has not been created yet in this session
- **THEN** the request is buffered until the Favorites page is created
- **AND** the tapped artist's releases panel opens once the page is available

#### Scenario: Back after navigating to the artist page

- **WHEN** the user tapped an artist header and the artist's releases panel is shown
- **AND** the user presses back
- **THEN** the artist's releases panel closes
- **AND** the main pager returns to the New Releases page
- **AND** the bottom navigation bar highlights the Releases tab
