## Why

The media screen displays release details (tracks, media items) but does not show external links (streaming services, official pages, etc.) that are already fetched from MusicBrainz and stored in the database. Users cannot access these links from the media screen, even though the data is available. The favorite artist page already has a working horizontal scrolling bar with resource links (`ResourcesRowFlow`), and the same pattern should be applied to the media screen for consistency.

## What Changes

- Add a horizontal scrolling resources bar to the media screen UI, displaying external links grouped by type (streaming, wiki, official, etc.)
- Expose media resources from the data layer through the repository to the UI component
- Reuse the existing `ResourcesRowFlow` and `ResourceChip` components from the releases panel
- Add a query to `MediaDao` to fetch resources for a release
- Add a method to `MediaRepository` to expose resources as a Flow
- Update `MediaDetails` component to collect and expose resources to the UI

## Capabilities

### New Capabilities
- `media-resources-bar`: Display external links (streaming services, official pages, etc.) in a horizontal scrolling bar on the media screen, grouped by resource type

### Modified Capabilities
<!-- No existing specs need modification -->

## Impact

- **Data layer**: Add query to `MediaDao` to fetch resources by release ID
- **Repository layer**: Add method to `MediaRepository` interface and implementation to expose resources
- **Domain layer**: Update `MediaDetails` component to collect resources and expose them to UI
- **UI layer**: Add `ResourcesRowFlow` to `MediaPanelUi` above the media list
- **Dependencies**: Reuses existing `ResourcesRowFlow`, `ResourceChip`, and `Resource` model - no new dependencies
