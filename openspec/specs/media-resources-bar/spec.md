# Media Resources Bar Capability

## Purpose

The Media Resources Bar displays a horizontal scrolling bar of external links (streaming, wiki, official, etc.) on the media screen for a release. Resources are loaded from the local Room database and grouped by type into expandable chips. The bar reuses existing `ResourcesRowFlow` and `ResourceChip` components from the releases panel for visual consistency with the artist page.

## Requirements

### Requirement: Media screen displays resources bar

The system SHALL display a horizontal scrolling bar with external links on the media screen when resources are available for the release.

#### Scenario: Resources available for release

- **WHEN** the user opens the media screen for a release that has external links in the database
- **THEN** the system displays a horizontal scrolling bar above the media list containing all resources grouped by type

#### Scenario: No resources for release

- **WHEN** the user opens the media screen for a release that has no external links in the database
- **THEN** the system does NOT display the resources bar

### Requirement: Resources grouped by type

The system SHALL group resources by their type (streaming, wiki, official, etc.) in the resources bar.

#### Scenario: Multiple resources of same type

- **WHEN** a release has multiple resources of the same type (e.g., 3 streaming links)
- **THEN** the system displays a single chip for that type that expands to show all links when clicked

#### Scenario: Single resource of a type

- **WHEN** a release has exactly one resource of a type
- **THEN** the system displays a chip that opens the link directly when clicked

### Requirement: Resources loaded from local database

The system SHALL load resources from the local Room database, not from the network.

#### Scenario: Resources already synced

- **WHEN** the media screen is opened after media has been synced
- **THEN** the system displays resources from the local database without making network calls

### Requirement: Resources bar uses existing UI components

The system SHALL reuse the existing `ResourcesRowFlow` and `ResourceChip` components from the releases panel.

#### Scenario: Consistent UI with artist page

- **WHEN** the resources bar is displayed on the media screen
- **THEN** the bar uses the same visual style and interaction patterns as the artist page resources bar
