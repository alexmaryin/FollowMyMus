## 1. Data Layer

- [x] 1.1 Add `getReleaseResources(releaseId: String): Flow<List<MediaResourceEntity>>` query to `MediaDao`
- [x] 1.2 Verify `MediaResourceEntity.toResource()` mapper exists and works correctly

## 2. Repository Layer

- [x] 2.1 Add `getReleaseResources(releaseId: String): Flow<Map<String, List<Resource>>>` method to `MediaRepository` interface
- [x] 2.2 Implement `getReleaseResources` in `ApiMediaRepository` using DAO query and mapper

## 3. Domain Layer

- [x] 3.1 Add `resources: Value<Map<String, List<Resource>>>` property to `MediaDetails` component
- [x] 3.2 Collect resources from repository in `MediaDetails` init block

## 4. UI Layer

- [x] 4.1 Add `ResourcesRowFlow` import to `MediaPanelUi`
- [x] 4.2 Render `ResourcesRowFlow` above `LazyVerticalStaggeredGrid` in `MediaPanelUi`, passing `state.resources`

## 5. Testing

- [x] 5.1 Add fake implementation of `getReleaseResources` to `FakePagingSearchEngine` or test repository
- [x] 5.2 Verify resources bar appears when resources are available
- [x] 5.3 Verify resources bar is hidden when no resources exist
