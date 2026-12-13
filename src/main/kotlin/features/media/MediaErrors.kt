package features.media

import common.ApiException
import io.ktor.http.*

/** Errors thrown by the media feature */

class MediaTooLargeException(maxBytes: Int) : ApiException(
    HttpStatusCode.PayloadTooLarge,
    "file_too_large",
    "The file exceeds the maximum size of ${maxBytes / (1024 * 1024)} MB.",
)

class UnsupportedImageException : ApiException(
    HttpStatusCode.UnsupportedMediaType,
    "unsupported_image_type",
    "Only valid JPEG and PNG images are supported."
)

class ImageTooLargeException : ApiException(
    HttpStatusCode.UnprocessableEntity,
    "image_dimensions_too_large",
    "The image dimensions are too large. Please resize it before uploading.",
)

class MediaNotFoundException : ApiException(
    HttpStatusCode.NotFound,
    "media_not_found",
    "Media not found."
)
