/** Plenty for reading a receipt. */
const LONGEST_SIDE = 2500

/** A smaller JPEG copy of a photo, as base64, so that it is quick to send. */
export async function shrinkPhoto(file: File) {
  const image = await createImageBitmap(file)
  const scale = Math.min(1, LONGEST_SIDE / Math.max(image.width, image.height))
  const canvas = document.createElement('canvas')
  canvas.width = Math.max(1, Math.round(image.width * scale))
  canvas.height = Math.max(1, Math.round(image.height * scale))
  const context = canvas.getContext('2d')!
  // A JPEG cannot be see-through, and would turn that part black.
  context.fillStyle = 'white'
  context.fillRect(0, 0, canvas.width, canvas.height)
  context.drawImage(image, 0, 0, canvas.width, canvas.height)
  image.close()
  return canvas.toDataURL('image/jpeg', 0.85).split(',')[1]
}
