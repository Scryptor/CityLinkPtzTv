package tv.citylink.app.camera

internal data class Camera(val id: String, val title: String, val cover: String? = null)

internal sealed interface CameraListState {
    data object Idle : CameraListState
    data object Loading : CameraListState
    data object Empty : CameraListState
    data object Offline : CameraListState
    data object Failed : CameraListState
    data object Denied : CameraListState
    class Ready(val items: List<Camera>) : CameraListState
}
